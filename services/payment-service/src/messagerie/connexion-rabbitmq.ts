import {
  Injectable,
  Logger,
  OnApplicationShutdown,
  OnModuleInit,
} from '@nestjs/common';
import {
  connect,
  type Channel,
  type ChannelModel,
  type ConfirmChannel,
  type ConsumeMessage,
  type Options,
  type RecoveringChannelModel,
} from 'amqplib';
import { lireConfigRabbitmq, type ConfigRabbitmq } from '../config/rabbitmq.js';
import { EXCHANGE } from './enveloppe.js';

/** Ce que le consommateur décide pour un message reçu. */
export type Decision =
  /** Traité : retiré de la file. */
  | 'ack'
  /** Jamais traitable : vers la file morte tout de suite. */
  | 'rejeter'
  /** Échec passager : nouvel essai espacé par la file « .attente » (ADR-0010). */
  | 'reessayer';

export type TraitementMessage = (message: ConsumeMessage) => Promise<Decision>;

/** Ce dont le relais de l'outbox a besoin : publier et attendre l'accusé de réception. */
export interface Publieur {
  publier(
    type: string,
    corps: Buffer,
    proprietes: { messageId: string; correlationId: string },
  ): Promise<void>;
}

const DELAI_CONFIRMATION_MS = 5_000;
/** En-tête du message : le nombre de tentatives déjà reportées (comme les services Java). */
export const EN_TETE_TENTATIVE = 'tentative';

/**
 * La connexion à RabbitMQ, avec la reprise automatique d'amqplib :
 * - le service démarre même si RabbitMQ est arrêté (waitForConnect: false), comme les
 *   services Spring Boot : les paiements attendront, rien n'est perdu ;
 * - à chaque (re)connexion, `setup` recrée le canal de publication (avec accusés de
 *   réception) et le canal de consommation ;
 * - si la file n'existe pas encore (topologie pas importée), `setup` échoue et une nouvelle
 *   tentative est programmée : l'équivalent de missing-queues-fatal: false.
 */
@Injectable()
export class ConnexionRabbitmq
  implements Publieur, OnModuleInit, OnApplicationShutdown
{
  private readonly journal = new Logger(ConnexionRabbitmq.name);
  private readonly config: ConfigRabbitmq = lireConfigRabbitmq(process.env);
  private connexion?: RecoveringChannelModel;
  private publication?: ConfirmChannel;
  private traitement?: TraitementMessage;
  private arret = false;
  /** Un seul avertissement par panne, pas un à chaque tentative. */
  private enPanne = false;

  /** À appeler avant le démarrage : la fonction qui traite chaque message reçu. */
  ecouter(traitement: TraitementMessage): void {
    this.traitement = traitement;
  }

  async onModuleInit(): Promise<void> {
    this.connexion = await connect(this.config.connexion, {
      recovery: {
        waitForConnect: false,
        initialDelay: 500,
        maxDelay: 10_000,
        setup: (modele: ChannelModel) => this.preparer(modele),
      },
    });
    this.connexion.on('connect', () => {
      this.enPanne = false;
      this.journal.log(`Connecté à RabbitMQ (${this.config.adresse})`);
    });
    this.connexion.on('disconnect', (erreur: Error) => {
      this.publication = undefined;
      this.signalerPanne(erreur);
    });
    this.connexion.on('connect-failed', (erreur: Error) =>
      this.signalerPanne(erreur),
    );
    this.connexion.on('error', (erreur: Error) => this.signalerPanne(erreur));
  }

  async onApplicationShutdown(): Promise<void> {
    this.arret = true;
    await this.connexion?.close();
  }

  /** Publie dans commerce.events et attend l'accusé de réception de RabbitMQ. */
  async publier(
    type: string,
    corps: Buffer,
    proprietes: { messageId: string; correlationId: string },
  ): Promise<void> {
    await this.publierConfirme(EXCHANGE, type, corps, {
      messageId: proprietes.messageId,
      correlationId: proprietes.correlationId,
      type,
    });
  }

  /** Publie et attend l'accusé de réception de RabbitMQ (5 s au plus). */
  private async publierConfirme(
    exchange: string,
    cle: string,
    corps: Buffer,
    options: Options.Publish,
  ): Promise<void> {
    const canal = this.publication;
    if (canal === undefined) {
      throw new Error(`RabbitMQ non connecté (${this.config.adresse})`);
    }
    await new Promise<void>((resolve, reject) => {
      const delai = setTimeout(
        () => reject(new Error('Accusé de réception non reçu en 5 s')),
        DELAI_CONFIRMATION_MS,
      );
      canal.publish(
        exchange,
        cle,
        corps,
        {
          // Persistant : RabbitMQ l'écrit sur disque, il survit à un redémarrage.
          persistent: true,
          contentType: 'application/json',
          contentEncoding: 'utf-8',
          ...options,
        },
        (erreur) => {
          clearTimeout(delai);
          if (erreur) {
            reject(
              erreur instanceof Error ? erreur : new Error(String(erreur)),
            );
          } else {
            resolve();
          }
        },
      );
    });
  }

  /** Appelé par amqplib après chaque connexion réussie. */
  private async preparer(modele: ChannelModel): Promise<void> {
    const publication = await modele.createConfirmChannel();
    const consommation = await modele.createChannel();
    // Un canal fermé par une erreur (accusé sur un message inconnu...) : on ferme la connexion
    // pour que la reprise automatique reconstruise tout proprement.
    for (const canal of [publication, consommation]) {
      canal.on('error', (erreur: Error) => this.signalerPanne(erreur));
      canal.on('close', () => {
        if (!this.arret) {
          modele.close().catch(() => undefined);
        }
      });
    }
    await consommation.prefetch(this.config.prefetch);
    // Vérifie que la file existe (sinon erreur : setup échoue, nouvel essai programmé).
    await consommation.checkQueue(this.config.file);
    await consommation.consume(this.config.file, (message) => {
      if (message !== null) {
        void this.recevoir(consommation, message);
      }
    });
    this.publication = publication;
  }

  private async recevoir(
    canal: Channel,
    message: ConsumeMessage,
  ): Promise<void> {
    let decision: Decision;
    try {
      decision =
        this.traitement === undefined
          ? 'reessayer'
          : await this.traitement(message);
    } catch (erreur) {
      this.journal.error(erreur, 'Erreur imprévue pendant le traitement');
      decision = 'reessayer';
    }
    const action =
      decision === 'reessayer' ? await this.reporter(message) : decision;
    try {
      if (action === 'ack') {
        canal.ack(message);
      } else {
        // requeue=false : la file quorum l'envoie dans sa file morte (dead-letter) ;
        // requeue=true : remis tout de suite (filet de sécurité, x-delivery-limit 4).
        canal.nack(message, false, action === 'relivrer');
      }
    } catch (erreur) {
      // Canal fermé entre-temps : RabbitMQ relivrera le message, l'idempotence l'absorbera.
      this.journal.warn(
        `Accusé impossible (${String(erreur)}) : message relivré plus tard`,
      );
    }
  }

  /**
   * Nouvel essai espacé (ADR-0010) : copie dans « file.attente » avec une tentative de plus,
   * que RabbitMQ renvoie dans la file après son délai (10 s). La copie est confirmée AVANT que
   * l'original soit retiré : rien n'est perdu (un doublon éventuel est absorbé par l'idempotence).
   *
   * @returns ce qu'il faut faire de l'original : le retirer (copie faite), l'envoyer en file
   *          morte (tentatives épuisées), ou le relivrer tout de suite (RabbitMQ injoignable)
   */
  private async reporter(
    message: ConsumeMessage,
  ): Promise<'ack' | 'rejeter' | 'relivrer'> {
    const entetes = (message.properties.headers ?? {}) as Record<
      string,
      unknown
    >;
    const faites = Number(entetes[EN_TETE_TENTATIVE] ?? 0) || 0;
    if (faites >= this.config.tentativesMax) {
      this.journal.error(
        `Échec après ${faites} tentatives : message envoyé dans la file morte`,
      );
      return 'rejeter';
    }
    const p = message.properties;
    try {
      // Exchange par défaut ('') : la clé de routage est le nom de la file.
      await this.publierConfirme(
        '',
        `${this.config.file}.attente`,
        message.content,
        {
          contentType: p.contentType as string | undefined,
          contentEncoding: p.contentEncoding as string | undefined,
          messageId: p.messageId as string | undefined,
          correlationId: p.correlationId as string | undefined,
          type: p.type as string | undefined,
          headers: { ...entetes, [EN_TETE_TENTATIVE]: faites + 1 },
        },
      );
    } catch (erreur) {
      this.journal.warn(
        `Report impossible (${String(erreur)}) : message relivré tout de suite`,
      );
      return 'relivrer';
    }
    this.journal.warn(
      `Échec passager : nouvel essai après le délai de la file d’attente (tentative ${faites + 1}/${this.config.tentativesMax})`,
    );
    return 'ack';
  }

  private signalerPanne(erreur: Error): void {
    if (this.arret || this.enPanne) {
      return;
    }
    this.enPanne = true;
    this.journal.warn(
      `RabbitMQ injoignable (${this.config.adresse}) : ${erreur.message}. Nouvelle tentative automatique.`,
    );
  }
}

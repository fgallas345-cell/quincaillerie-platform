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
  /** Échec passager : remis dans la file (file morte après 4 livraisons, ADR-0007). */
  | 'relivrer';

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
        EXCHANGE,
        type,
        corps,
        {
          // Persistant : RabbitMQ l'écrit sur disque, il survit à un redémarrage.
          persistent: true,
          contentType: 'application/json',
          contentEncoding: 'utf-8',
          messageId: proprietes.messageId,
          correlationId: proprietes.correlationId,
          type,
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
          ? 'relivrer'
          : await this.traitement(message);
    } catch (erreur) {
      this.journal.error(erreur, 'Erreur imprévue pendant le traitement');
      decision = 'relivrer';
    }
    try {
      if (decision === 'ack') {
        canal.ack(message);
      } else {
        // requeue=false : la file quorum l'envoie dans sa file morte (dead-letter).
        canal.nack(message, false, decision === 'relivrer');
      }
    } catch (erreur) {
      // Canal fermé entre-temps : RabbitMQ relivrera le message, l'idempotence l'absorbera.
      this.journal.warn(
        `Accusé impossible (${String(erreur)}) : message relivré plus tard`,
      );
    }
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

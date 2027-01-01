import {
  Injectable,
  Logger,
  OnApplicationShutdown,
  OnModuleInit,
} from '@nestjs/common';
import {
  connect,
  type ChannelModel,
  type ConfirmChannel,
  type RecoveringChannelModel,
} from 'amqplib';
import { lireConfigRabbitmq, type ConfigRabbitmq } from '../config/rabbitmq.js';
import { EXCHANGE } from './enveloppe.js';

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
 * La connexion à RabbitMQ pour PUBLIER (ADR-0009, même code que payment-service sans la partie
 * consommation) : reprise automatique d'amqplib, démarrage même si RabbitMQ est arrêté (le
 * catalogue reste utilisable, les événements attendent dans l'outbox), canal avec accusés de
 * réception recréé à chaque reconnexion.
 */
@Injectable()
export class ConnexionRabbitmq
  implements Publieur, OnModuleInit, OnApplicationShutdown
{
  private readonly journal = new Logger(ConnexionRabbitmq.name);
  private readonly config: ConfigRabbitmq = lireConfigRabbitmq(process.env);
  private connexion?: RecoveringChannelModel;
  private publication?: ConfirmChannel;
  private arret = false;
  /** Un seul avertissement par panne, pas un à chaque tentative. */
  private enPanne = false;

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
    publication.on('error', (erreur: Error) => this.signalerPanne(erreur));
    publication.on('close', () => {
      if (!this.arret) {
        modele.close().catch(() => undefined);
      }
    });
    this.publication = publication;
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

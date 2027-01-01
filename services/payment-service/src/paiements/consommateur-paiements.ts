import { Injectable, Logger, OnModuleInit } from '@nestjs/common';
import type { ConsumeMessage } from 'amqplib';
import { PinoLogger } from 'nestjs-pino';
import {
  ConnexionRabbitmq,
  type Decision,
} from '../messagerie/connexion-rabbitmq.js';
import {
  EvenementInvalide,
  estUuid,
  lireEnveloppe,
  type Enveloppe,
} from '../messagerie/enveloppe.js';
import {
  PaiementsService,
  type PaiementDemande,
  type RemboursementDemande,
} from './paiements.service.js';

const TELEPHONE = /^\+?[0-9]{9,15}$/;

/**
 * Lit la file payment-service.evenements et confie chaque message à PaiementsService.
 *
 * - Message traité : accusé de réception, il quitte la file.
 * - Message qui ne pourra JAMAIS être traité (illisible, type inconnu, champ absent) : file
 *   morte tout de suite, où il reste visible, au lieu d'être relivré pour rien.
 * - Échec passager (base indisponible) : remis dans la file ; au-delà de 4 livraisons, la file
 *   quorum l'envoie dans la file morte (ADR-0007).
 *
 * Chaque traitement tourne dans un contexte de log qui porte le correlationId du message :
 * toutes les lignes écrites pendant ce traitement le contiennent, comme pour une requête HTTP.
 */
@Injectable()
export class ConsommateurPaiements implements OnModuleInit {
  private readonly journal = new Logger(ConsommateurPaiements.name);

  constructor(
    private readonly connexion: ConnexionRabbitmq,
    private readonly paiements: PaiementsService,
    private readonly pino: PinoLogger,
  ) {}

  onModuleInit(): void {
    this.connexion.ecouter((message) => this.traiter(message));
  }

  async traiter(message: ConsumeMessage): Promise<Decision> {
    let enveloppe: Enveloppe<Record<string, unknown>>;
    try {
      enveloppe = lireEnveloppe(message.content);
    } catch (erreur) {
      this.journal.error(`${String(erreur)} : envoyé dans la file morte`);
      return 'rejeter';
    }
    return this.pino.runInContext(() => this.distribuer(enveloppe), {
      bindings: { correlationId: enveloppe.correlationId },
    });
  }

  private async distribuer(
    enveloppe: Enveloppe<Record<string, unknown>>,
  ): Promise<Decision> {
    try {
      switch (enveloppe.type) {
        case 'paiement.demande':
          await this.paiements.traiterPaiementDemande(
            enveloppe.eventId,
            paiementDemande(enveloppe.data),
            enveloppe.correlationId,
          );
          return 'ack';
        case 'remboursement.demande':
          await this.paiements.traiterRemboursementDemande(
            enveloppe.eventId,
            remboursementDemande(enveloppe.data),
          );
          return 'ack';
        default:
          throw new EvenementInvalide(
            `Type d'événement non géré : ${enveloppe.type}`,
          );
      }
    } catch (erreur) {
      if (erreur instanceof EvenementInvalide) {
        this.journal.error(
          `Événement invalide (${enveloppe.type}, ${enveloppe.eventId}) : ${erreur.message}. Envoyé dans la file morte.`,
        );
        return 'rejeter';
      }
      this.journal.error(
        erreur,
        `Échec du traitement de ${enveloppe.type} ${enveloppe.eventId} : nouvel essai`,
      );
      return 'relivrer';
    }
  }
}

function paiementDemande(data: Record<string, unknown>): PaiementDemande {
  const { commandeId, montant, telephone } = data;
  if (
    !estUuid(commandeId) ||
    typeof montant !== 'number' ||
    !Number.isSafeInteger(montant) ||
    montant < 1 ||
    typeof telephone !== 'string' ||
    !TELEPHONE.test(telephone)
  ) {
    // Jamais les données dans le message d'erreur : elles contiennent le téléphone.
    throw new EvenementInvalide('paiement.demande incomplet ou mal formé');
  }
  return { commandeId, montant, telephone };
}

function remboursementDemande(
  data: Record<string, unknown>,
): RemboursementDemande {
  const { commandeId, paiementId } = data;
  if (!estUuid(commandeId) || !estUuid(paiementId)) {
    throw new EvenementInvalide('remboursement.demande incomplet ou mal formé');
  }
  return { commandeId, paiementId };
}

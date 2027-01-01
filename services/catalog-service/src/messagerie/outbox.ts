import { randomUUID } from 'node:crypto';
import { Injectable } from '@nestjs/common';
import type { EntityManager } from 'typeorm';
import type { Enveloppe } from './enveloppe.js';
import { MessageSortant } from './message-sortant.entity.js';

/**
 * Écrit un événement dans la table outbox, DANS la transaction en cours (ADR-0008).
 *
 * On exige le `manager` d'une transaction ouverte : c'est l'équivalent de
 * Propagation.MANDATORY des services Spring Boot. L'événement et la donnée sont enregistrés
 * ensemble, ou pas du tout ; appeler cette méthode hors transaction est une erreur immédiate.
 */
@Injectable()
export class Outbox {
  async enregistrer(
    manager: EntityManager,
    type: string,
    data: object,
    correlationId: string,
  ): Promise<void> {
    if (manager.queryRunner?.isTransactionActive !== true) {
      throw new Error(`Outbox : ${type} doit être écrit dans une transaction`);
    }
    const maintenant = new Date();
    const enveloppe: Enveloppe<object> = {
      eventId: randomUUID(),
      type,
      version: 1,
      occurredAt: maintenant.toISOString(),
      correlationId,
      data,
    };
    await manager.insert(MessageSortant, {
      id: enveloppe.eventId,
      type,
      contenu: enveloppe,
      creeLe: maintenant,
      publieLe: null,
      tentatives: 0,
      derniereErreur: null,
    });
  }
}

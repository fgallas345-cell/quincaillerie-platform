import { Injectable } from '@nestjs/common';
import type { EntityManager } from 'typeorm';

/**
 * Idempotence des consommateurs (ADR-0008, R-05) : chaque eventId traité est enregistré dans
 * evenement_traite, DANS la transaction qui applique son effet. Message rejoué : l'insertion ne
 * fait rien et le message est ignoré. Traitement en échec : tout est annulé, insertion comprise,
 * et le message sera retraité.
 */
@Injectable()
export class RegistreIdempotence {
  /** @returns vrai si l'événement est nouveau (à traiter), faux s'il a déjà été traité */
  async marquerTraite(
    manager: EntityManager,
    eventId: string,
    type: string,
  ): Promise<boolean> {
    const lignes: unknown[] = await manager.query(
      `INSERT INTO evenement_traite (event_id, type, traite_le) VALUES ($1, $2, now())
       ON CONFLICT (event_id) DO NOTHING RETURNING event_id`,
      [eventId, type],
    );
    return lignes.length === 1;
  }
}

import { Column, Entity, PrimaryColumn } from 'typeorm';

/** Un message déjà traité (idempotence, R-05). Écrit dans la transaction de son effet. */
@Entity({ name: 'evenement_traite' })
export class EvenementTraite {
  @PrimaryColumn({ name: 'event_id', type: 'uuid' })
  eventId: string;

  @Column({ type: 'varchar', length: 64 })
  type: string;

  @Column({ name: 'traite_le', type: 'timestamptz' })
  traiteLe: Date;
}

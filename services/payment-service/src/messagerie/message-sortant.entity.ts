import {
  Column,
  Entity,
  Generated,
  Index,
  PrimaryColumn,
  Unique,
} from 'typeorm';
import type { Enveloppe } from './enveloppe.js';

/** Une ligne de l'outbox : un événement à publier, avec son état d'envoi (ADR-0008). */
@Entity({ name: 'outbox' })
@Unique('uk_outbox_numero', ['numero'])
@Index('ix_outbox_en_attente', ['numero'], { where: 'publie_le IS NULL' })
export class MessageSortant {
  /** = eventId du message. */
  @PrimaryColumn({ type: 'uuid' })
  id: string;

  /** Ordre d'écriture, attribué par la base (GENERATED ALWAYS AS IDENTITY). */
  @Column({
    type: 'bigint',
    generatedIdentity: 'ALWAYS',
    insert: false,
    update: false,
  })
  @Generated('increment')
  numero: string;

  @Column({ type: 'varchar', length: 64 })
  type: string;

  /** L'enveloppe complète, telle qu'elle sera publiée. */
  @Column({ type: 'jsonb' })
  contenu: Enveloppe<object>;

  @Column({ name: 'cree_le', type: 'timestamptz' })
  creeLe: Date;

  @Column({ name: 'publie_le', type: 'timestamptz', nullable: true })
  publieLe: Date | null;

  @Column({ type: 'integer', default: 0 })
  tentatives: number;

  @Column({
    name: 'derniere_erreur',
    type: 'varchar',
    length: 500,
    nullable: true,
  })
  derniereErreur: string | null;
}

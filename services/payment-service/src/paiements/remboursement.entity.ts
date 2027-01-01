import {
  Check,
  Column,
  Entity,
  JoinColumn,
  ManyToOne,
  PrimaryColumn,
  Unique,
} from 'typeorm';
import { entierFcfa } from '../base-de-donnees/entier-fcfa.transformer.js';
import { Paiement } from './paiement.entity.js';

/** Un remboursement simulé : l'argent d'un paiement est rendu au client (R-04). */
@Entity({ name: 'remboursement' })
@Unique('uk_remboursement_paiement', ['paiementId'])
@Check('ck_remboursement_montant_positif', `montant > 0`)
export class Remboursement {
  @PrimaryColumn({ type: 'uuid' })
  id: string;

  @ManyToOne(() => Paiement, { nullable: false })
  @JoinColumn({
    name: 'paiement_id',
    foreignKeyConstraintName: 'fk_remboursement_paiement',
  })
  paiement?: Paiement;

  @Column({ name: 'paiement_id', type: 'uuid' })
  paiementId: string;

  @Column({ type: 'bigint', transformer: entierFcfa })
  montant: number;

  @Column({ type: 'varchar', length: 255 })
  motif: string;

  @Column({ name: 'cree_le', type: 'timestamptz' })
  creeLe: Date;
}

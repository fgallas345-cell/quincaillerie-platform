import { Check, Column, Entity, Index, PrimaryColumn } from 'typeorm';
import { entierFcfa } from '../base-de-donnees/entier-fcfa.transformer.js';

/**
 * EN_ATTENTE : l'opérateur n'a pas répondu ; REUSSI, ECHOUE : sa réponse ; REMBOURSE : payé,
 * puis rendu (paiement arrivé sur une commande annulée, R-04).
 */
export type StatutPaiement = 'EN_ATTENTE' | 'REUSSI' | 'ECHOUE' | 'REMBOURSE';

/**
 * Un paiement Mobile Money simulé, pour une commande.
 *
 * Chaque contrainte de la migration est aussi déclarée ici, sous le même nom : sinon TypeORM
 * la croirait en trop (test « zéro différence » de schema.e2e-spec.ts).
 */
@Entity({ name: 'paiement' })
@Check(
  'ck_paiement_statut',
  `statut IN ('EN_ATTENTE', 'REUSSI', 'ECHOUE', 'REMBOURSE')`,
)
@Check('ck_paiement_montant_positif', `montant > 0`)
@Index('ix_paiement_commande', ['commandeId'])
@Index('uk_paiement_reussi_par_commande', ['commandeId'], {
  unique: true,
  where: `statut = 'REUSSI'`,
})
export class Paiement {
  @PrimaryColumn({ type: 'uuid' })
  id: string;

  @Column({ name: 'commande_id', type: 'uuid' })
  commandeId: string;

  @Column({ type: 'bigint', transformer: entierFcfa })
  montant: number;

  @Column({ name: 'telephone_masque', type: 'varchar', length: 20 })
  telephoneMasque: string;

  @Column({ type: 'varchar', length: 20 })
  statut: StatutPaiement;

  @Column({ type: 'varchar', length: 255, nullable: true })
  motif: string | null;

  @Column({ name: 'cree_le', type: 'timestamptz' })
  creeLe: Date;

  @Column({ name: 'modifie_le', type: 'timestamptz' })
  modifieLe: Date;
}

import {
  Check,
  Column,
  CreateDateColumn,
  Entity,
  Index,
  JoinColumn,
  ManyToOne,
  PrimaryColumn,
  Unique,
  UpdateDateColumn,
  VersionColumn,
} from 'typeorm';
import { entierFcfa } from '../base-de-donnees/entier-fcfa.transformer.js';
import { Categorie } from './categorie.entity.js';

/**
 * Un produit du catalogue. Prix en FCFA entiers, identifiants UUID, dates en UTC.
 *
 * Chaque contrainte de la migration est aussi déclarée ici, sous le même nom : sinon
 * TypeORM la croirait en trop. L'index de recherche plein texte (ix_produit_nom_trgm)
 * n'est pas déclaré : TypeORM ne gère pas les index sur expression et les ignore.
 */
@Entity({ name: 'produit' })
@Unique('uk_produit_reference', ['reference'])
@Check('ck_produit_reference_format', `reference ~ '^[A-Z0-9-]{3,50}$'`)
@Check('ck_produit_prix_positif', `prix >= 0`)
@Check('ck_produit_nom_non_vide', `length(trim(nom)) > 0`)
@Index('ix_produit_categorie', ['categorieId'])
export class Produit {
  @PrimaryColumn({ type: 'uuid' })
  id: string;

  /** Référence commerciale, unique : « MRT-500 » (cahier des charges : référence unique). */
  @Column({ type: 'varchar', length: 50 })
  reference: string;

  /** Collation ICU française : tri de dictionnaire (migration 3). */
  @Column({ type: 'varchar', length: 200, collation: 'fr-x-icu' })
  nom: string;

  @Column({ type: 'text', nullable: true })
  description: string | null;

  /** Prix unitaire en FCFA. C'est ce prix qu'order-service copiera dans la commande. */
  @Column({ type: 'bigint', transformer: entierFcfa })
  prix: number;

  @ManyToOne(() => Categorie, { nullable: false })
  @JoinColumn({
    name: 'categorie_id',
    foreignKeyConstraintName: 'fk_produit_categorie',
  })
  categorie: Categorie;

  @Column({ name: 'categorie_id', type: 'uuid' })
  categorieId: string;

  /** Faux = désactivé par le gérant : plus commandable (EF-02), mais conservé. */
  @Column({ type: 'boolean', default: true })
  actif: boolean;

  @CreateDateColumn({ name: 'cree_le', type: 'timestamptz' })
  creeLe: Date;

  @UpdateDateColumn({ name: 'modifie_le', type: 'timestamptz' })
  modifieLe: Date;

  /** Verrou optimiste : deux gérants qui modifient le même produit ne s'écrasent pas. */
  @VersionColumn()
  version: number;
}

import {
  Check,
  Column,
  CreateDateColumn,
  Entity,
  PrimaryColumn,
  Unique,
} from 'typeorm';

/**
 * Une catégorie de produits (outillage, plomberie...). Les noms de colonnes et de
 * contraintes sont écrits explicitement, identiques à la migration SQL : un test vérifie
 * que TypeORM ne voit aucune différence entre les deux.
 */
@Entity({ name: 'categorie' })
@Unique('uk_categorie_code', ['code'])
@Unique('uk_categorie_nom', ['nom'])
@Check('ck_categorie_code_format', `code ~ '^[a-z0-9-]{2,50}$'`)
export class Categorie {
  @PrimaryColumn({ type: 'uuid' })
  id: string;

  /** Identifiant lisible et stable, utilisé dans les URL : « outillage ». */
  @Column({ type: 'varchar', length: 50 })
  code: string;

  /** Collation ICU française : tri de dictionnaire (migration 3). */
  @Column({ type: 'varchar', length: 100, collation: 'fr-x-icu' })
  nom: string;

  @CreateDateColumn({ name: 'cree_le', type: 'timestamptz' })
  creeLe: Date;
}

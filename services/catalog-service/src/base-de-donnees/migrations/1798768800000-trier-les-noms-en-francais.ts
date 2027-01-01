import { MigrationInterface, QueryRunner } from 'typeorm';

/**
 * Migration 3 : trier les noms selon les règles du français.
 *
 * Problème trouvé par les tests : l'image PostgreSQL Alpine trie avec la collation de la
 * bibliothèque C du système, qui compare les octets. Résultat : « Électricité » arrivait
 * APRÈS « Quincaillerie », car « É » a un code plus grand que toutes les lettres sans accent.
 *
 * La collation ICU « fr-x-icu » applique les règles d'un dictionnaire français
 * (é se range avec e, majuscules et minuscules ensemble). Elle est aussi identique d'une
 * machine à l'autre, contrairement aux collations du système.
 *
 * Nouvelle migration plutôt que modification de la migration 1 : celle-ci est déjà
 * appliquée sur des bases existantes.
 */
export class TrierLesNomsEnFrancais1798768800000 implements MigrationInterface {
  name = 'TrierLesNomsEnFrancais1798768800000';

  async up(requete: QueryRunner): Promise<void> {
    // Changer la collation reconstruit les index qui utilisent la colonne
    // (uk_categorie_nom, ix_produit_nom_trgm) : rapide sur une petite table.
    await requete.query(
      `ALTER TABLE categorie ALTER COLUMN nom TYPE VARCHAR(100) COLLATE "fr-x-icu"`,
    );
    await requete.query(
      `ALTER TABLE produit ALTER COLUMN nom TYPE VARCHAR(200) COLLATE "fr-x-icu"`,
    );
  }

  async down(requete: QueryRunner): Promise<void> {
    await requete.query(
      `ALTER TABLE produit ALTER COLUMN nom TYPE VARCHAR(200) COLLATE "default"`,
    );
    await requete.query(
      `ALTER TABLE categorie ALTER COLUMN nom TYPE VARCHAR(100) COLLATE "default"`,
    );
  }
}

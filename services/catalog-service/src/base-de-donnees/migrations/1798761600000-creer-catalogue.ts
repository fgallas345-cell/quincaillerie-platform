import { MigrationInterface, QueryRunner } from 'typeorm';

/**
 * Migration 1 : catégories et produits.
 *
 * Écrite à la main, en SQL, comme les migrations Flyway d'order-service : on lit
 * exactement ce qui sera exécuté. Le nombre dans le nom (1798761600000 = 1er janvier 2027,
 * en millisecondes) fixe l'ordre d'exécution. Une migration fusionnée ne se modifie
 * jamais : une correction est une nouvelle migration.
 */
export class CreerCatalogue1798761600000 implements MigrationInterface {
  name = 'CreerCatalogue1798761600000';

  async up(requete: QueryRunner): Promise<void> {
    // pg_trgm : index qui accélèrent la recherche d'un mot au milieu d'un nom
    // (« marteau » dans « Marteau de charpentier »), utile pour EF-01.
    await requete.query(`CREATE EXTENSION IF NOT EXISTS pg_trgm`);

    await requete.query(`
      CREATE TABLE categorie (
        id        UUID          PRIMARY KEY,
        code      VARCHAR(50)   NOT NULL,
        nom       VARCHAR(100)  NOT NULL,
        cree_le   TIMESTAMPTZ   NOT NULL DEFAULT now(),

        CONSTRAINT uk_categorie_code UNIQUE (code),
        CONSTRAINT uk_categorie_nom UNIQUE (nom),
        -- Code en minuscules, chiffres et tirets : il apparaît dans les URL.
        CONSTRAINT ck_categorie_code_format CHECK (code ~ '^[a-z0-9-]{2,50}$')
      )`);

    await requete.query(`
      CREATE TABLE produit (
        id            UUID          PRIMARY KEY,
        reference     VARCHAR(50)   NOT NULL,
        nom           VARCHAR(200)  NOT NULL,
        description   TEXT,
        -- FCFA entiers : pas de virgule, pas d'arrondi.
        prix          BIGINT        NOT NULL,
        categorie_id  UUID          NOT NULL,
        actif         BOOLEAN       NOT NULL DEFAULT true,
        cree_le       TIMESTAMPTZ   NOT NULL DEFAULT now(),
        modifie_le    TIMESTAMPTZ   NOT NULL DEFAULT now(),
        -- Verrou optimiste, incrémenté par TypeORM à chaque mise à jour.
        version       INTEGER       NOT NULL,

        -- Clé étrangère nommée : le nom apparaît dans les erreurs, et l'entité le déclare.
        CONSTRAINT fk_produit_categorie FOREIGN KEY (categorie_id) REFERENCES categorie (id),
        -- Cahier des charges : référence produit unique.
        CONSTRAINT uk_produit_reference UNIQUE (reference),
        CONSTRAINT ck_produit_reference_format CHECK (reference ~ '^[A-Z0-9-]{3,50}$'),
        CONSTRAINT ck_produit_prix_positif CHECK (prix >= 0),
        CONSTRAINT ck_produit_nom_non_vide CHECK (length(trim(nom)) > 0)
      )`);

    // Filtre « par catégorie » (EF-01) ; la clé étrangère n'est pas indexée toute seule.
    await requete.query(
      `CREATE INDEX ix_produit_categorie ON produit (categorie_id)`,
    );
    // Recherche « par nom » insensible à la casse et au milieu du mot (EF-01).
    await requete.query(
      `CREATE INDEX ix_produit_nom_trgm ON produit USING gin (lower(nom) gin_trgm_ops)`,
    );
  }

  /**
   * Retour arrière, pour le développement seulement : en production, on corrige par une
   * nouvelle migration plutôt que de supprimer des données.
   */
  async down(requete: QueryRunner): Promise<void> {
    await requete.query(`DROP TABLE produit`);
    await requete.query(`DROP TABLE categorie`);
  }
}

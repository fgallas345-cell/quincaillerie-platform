import { MigrationInterface, QueryRunner } from 'typeorm';

/**
 * Migration 1 : paiements, remboursements, idempotence et outbox.
 *
 * Écrite à la main, en SQL, comme dans les autres services : on lit exactement ce qui sera
 * exécuté. Le nombre dans le nom (1798790400000 = 1er janvier 2027, 8 h UTC, en
 * millisecondes) fixe l'ordre d'exécution. Une migration fusionnée ne se modifie jamais : une
 * correction est une nouvelle migration.
 */
export class CreerPaiements1798790400000 implements MigrationInterface {
  name = 'CreerPaiements1798790400000';

  async up(requete: QueryRunner): Promise<void> {
    await requete.query(`
      CREATE TABLE paiement (
        id                UUID          PRIMARY KEY,
        commande_id       UUID          NOT NULL,
        -- En FCFA entiers, copié de paiement.demande.
        montant           BIGINT        NOT NULL,
        -- Donnée personnelle : seuls les deux derniers chiffres sont gardés (« *******01 »).
        -- Le numéro complet ne sert qu'à la simulation, au moment du paiement.
        telephone_masque  VARCHAR(20)   NOT NULL,
        -- EN_ATTENTE : l'opérateur n'a pas répondu (numéro en 99, R-03).
        statut            VARCHAR(20)   NOT NULL,
        -- Raison d'un refus, telle qu'envoyée dans paiement.echoue.
        motif             VARCHAR(255),
        cree_le           TIMESTAMPTZ   NOT NULL,
        modifie_le        TIMESTAMPTZ   NOT NULL,

        CONSTRAINT ck_paiement_statut CHECK (statut IN ('EN_ATTENTE', 'REUSSI', 'ECHOUE', 'REMBOURSE')),
        CONSTRAINT ck_paiement_montant_positif CHECK (montant > 0)
      )
    `);
    // Règle du cahier des charges, garantie par la base : un seul paiement réussi par commande.
    // Index partiel : l'unicité ne porte que sur les lignes REUSSI.
    await requete.query(
      `CREATE UNIQUE INDEX uk_paiement_reussi_par_commande ON paiement (commande_id) WHERE statut = 'REUSSI'`,
    );
    // GET /paiements?commandeId= : recherche par commande.
    await requete.query(
      `CREATE INDEX ix_paiement_commande ON paiement (commande_id)`,
    );

    await requete.query(`
      CREATE TABLE remboursement (
        id           UUID          PRIMARY KEY,
        paiement_id  UUID          NOT NULL,
        montant      BIGINT        NOT NULL,
        motif        VARCHAR(255)  NOT NULL,
        cree_le      TIMESTAMPTZ   NOT NULL,

        CONSTRAINT fk_remboursement_paiement FOREIGN KEY (paiement_id) REFERENCES paiement (id),
        -- Un paiement n'est remboursé qu'une fois, même si remboursement.demande arrive deux fois.
        CONSTRAINT uk_remboursement_paiement UNIQUE (paiement_id),
        CONSTRAINT ck_remboursement_montant_positif CHECK (montant > 0)
      )
    `);

    // Idempotence des consommateurs (ADR-0008, R-05), comme dans les services Spring Boot.
    await requete.query(`
      CREATE TABLE evenement_traite (
        event_id   UUID          PRIMARY KEY,
        type       VARCHAR(64)   NOT NULL,
        traite_le  TIMESTAMPTZ   NOT NULL
      )
    `);

    // L'outbox (ADR-0008) : même table que dans order-service et inventory-service.
    await requete.query(`
      CREATE TABLE outbox (
        id               UUID          PRIMARY KEY,
        -- Ordre d'écriture strict : les événements partent dans cet ordre.
        numero           BIGINT        GENERATED ALWAYS AS IDENTITY,
        type             VARCHAR(64)   NOT NULL,
        contenu          JSONB         NOT NULL,
        cree_le          TIMESTAMPTZ   NOT NULL,
        publie_le        TIMESTAMPTZ,
        tentatives       INTEGER       NOT NULL DEFAULT 0,
        derniere_erreur  VARCHAR(500),

        CONSTRAINT uk_outbox_numero UNIQUE (numero)
      )
    `);
    await requete.query(
      `CREATE INDEX ix_outbox_en_attente ON outbox (numero) WHERE publie_le IS NULL`,
    );
  }

  async down(requete: QueryRunner): Promise<void> {
    await requete.query(`DROP TABLE outbox`);
    await requete.query(`DROP TABLE evenement_traite`);
    await requete.query(`DROP TABLE remboursement`);
    await requete.query(`DROP TABLE paiement`);
  }
}

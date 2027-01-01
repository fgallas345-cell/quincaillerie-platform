import { MigrationInterface, QueryRunner } from 'typeorm';

/**
 * Migration 4 : l'outbox (ADR-0008), pour publier produit.cree. Même table que dans les autres
 * services : l'événement est écrit dans la transaction qui crée le produit, puis publié par le
 * relais, même si RabbitMQ était arrêté au moment de la création.
 */
export class CreerOutbox1798772400000 implements MigrationInterface {
  name = 'CreerOutbox1798772400000';

  async up(requete: QueryRunner): Promise<void> {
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
  }
}

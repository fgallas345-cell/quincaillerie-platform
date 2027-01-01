import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { connect, type Channel, type ChannelModel } from 'amqplib';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { DataSource } from 'typeorm';
import { inject } from 'vitest';
import { MessageSortant } from '../src/messagerie/message-sortant.entity.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';
import { FILE_PRODUITS_CREES } from './outils/constantes.js';
import { violations } from './outils/contrats.js';

/**
 * produit.cree de bout en bout (ADR-0008) : le produit et son événement sont écrits dans la même
 * transaction, puis le relais de l'outbox le publie dans commerce.events (vrai RabbitMQ, vraie
 * topologie). inventory-service s'en sert pour créer la ligne de stock du produit.
 */
describe('produit.cree (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;
  let connexion: ChannelModel;
  let canal: Channel;
  /** Messages lus mais destinés à un autre test (les fichiers tournent en parallèle). */
  const lus: Record<string, unknown>[] = [];
  const GERANT = { 'X-Role': 'GERANT' };

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    base = app.get(DataSource);
    const r = inject('rabbitmqDeTest');
    connexion = await connect({
      protocol: 'amqp',
      hostname: r.hote,
      port: r.port,
      username: r.utilisateur,
      password: r.motDePasse,
    });
    canal = await connexion.createChannel();
  });

  afterAll(async () => {
    await connexion.close();
    await app.close();
  });

  async function attendreProduitCree(
    produitId: string,
  ): Promise<Record<string, unknown>> {
    const limite = Date.now() + 10_000;
    while (Date.now() < limite) {
      const trouve = lus.find(
        (m) => (m.data as { produitId?: string }).produitId === produitId,
      );
      if (trouve !== undefined) {
        return trouve;
      }
      const message = await canal.get(FILE_PRODUITS_CREES, { noAck: true });
      if (message === false) {
        await new Promise((resolve) => setTimeout(resolve, 100));
      } else {
        lus.push(
          JSON.parse(message.content.toString('utf8')) as Record<
            string,
            unknown
          >,
        );
      }
    }
    throw new Error(`Aucun produit.cree pour ${produitId}`);
  }

  function creer(reference: string, correlationId: string) {
    return request(app.getHttpServer())
      .post('/api/v1/produits')
      .set(GERANT)
      .set('X-Correlation-Id', correlationId)
      .send({
        reference,
        nom: 'Clé à molette',
        prix: 6_000,
        categorie: 'outillage',
      });
  }

  it('créer un produit publie produit.cree, conforme au contrat, avec le correlationId de la requête', async () => {
    const reference = 'CLE-' + randomUUID().slice(0, 8).toUpperCase();

    const reponse = await creer(reference, 'catalogue-produit-0001').expect(
      201,
    );

    const message = await attendreProduitCree(reponse.body.id as string);
    expect(violations('produit.cree', message)).toEqual([]);
    expect(message.data).toEqual({ produitId: reponse.body.id, reference });
    expect(message.correlationId).toBe('catalogue-produit-0001');
    const ligne = await base
      .getRepository(MessageSortant)
      .findOneByOrFail({ id: message.eventId as string });
    expect(ligne.publieLe).not.toBeNull();
  });

  it('une référence déjà utilisée (409) ne publie rien : produit et événement, ou ni l’un ni l’autre', async () => {
    const reference = 'CLE-' + randomUUID().slice(0, 8).toUpperCase();
    await creer(reference, 'catalogue-produit-0002').expect(201);

    await creer(reference, 'catalogue-produit-0003').expect(409);

    // Compter les messages de CETTE référence : les autres fichiers de test, lancés en parallèle,
    // créent des produits en même temps (compter toute la table serait faux).
    const messages: unknown[] = await base.query(
      `SELECT 1 FROM outbox WHERE contenu->'data'->>'reference' = $1`,
      [reference],
    );
    expect(messages).toHaveLength(1);
  });
});

import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { DataSource } from 'typeorm';
import { Paiement } from '../src/paiements/paiement.entity.js';
import { Remboursement } from '../src/paiements/remboursement.entity.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/** L'API de lecture du gérant, les sondes et la documentation. */
describe('API HTTP (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    base = app.get(DataSource);
  });

  afterAll(async () => {
    await app.close();
  });

  async function creerPaiementRembourse(commandeId: string): Promise<string> {
    const id = randomUUID();
    const maintenant = new Date('2027-01-15T10:32:00Z');
    await base.getRepository(Paiement).insert({
      id,
      commandeId,
      montant: 9_000,
      telephoneMasque: '*******01',
      statut: 'REMBOURSE',
      motif: null,
      creeLe: maintenant,
      modifieLe: maintenant,
    });
    await base.getRepository(Remboursement).insert({
      id: randomUUID(),
      paiementId: id,
      montant: 9_000,
      motif: 'Remboursement demandé par order-service',
      creeLe: maintenant,
    });
    return id;
  }

  it('le gérant lit les paiements d’une commande, avec le remboursement', async () => {
    const commandeId = randomUUID();
    const id = await creerPaiementRembourse(commandeId);

    const reponse = await request(app.getHttpServer())
      .get('/api/v1/paiements')
      .query({ commandeId })
      .set('X-Role', 'GERANT')
      .expect(200);

    expect(reponse.body).toEqual([
      {
        id,
        commandeId,
        montant: 9_000,
        telephone: '*******01',
        statut: 'REMBOURSE',
        motif: null,
        creeLe: '2027-01-15T10:32:00.000Z',
        modifieLe: '2027-01-15T10:32:00.000Z',
        remboursement: {
          id: expect.any(String) as string,
          montant: 9_000,
          motif: 'Remboursement demandé par order-service',
          creeLe: '2027-01-15T10:32:00.000Z',
        },
      },
    ]);
  });

  it('une commande sans paiement donne une liste vide (et pas tous les remboursements)', async () => {
    await creerPaiementRembourse(randomUUID());

    const reponse = await request(app.getHttpServer())
      .get('/api/v1/paiements')
      .query({ commandeId: randomUUID() })
      .set('X-Role', 'GERANT')
      .expect(200);

    expect(reponse.body).toEqual([]);
  });

  it('401 sans rôle, 403 pour un client, au format Problem Details', async () => {
    const sansRole = await request(app.getHttpServer())
      .get('/api/v1/paiements')
      .query({ commandeId: randomUUID() })
      .expect(401);
    expect(sansRole.headers['content-type']).toContain(
      'application/problem+json',
    );

    const client = await request(app.getHttpServer())
      .get('/api/v1/paiements')
      .query({ commandeId: randomUUID() })
      .set('X-Role', 'CLIENT')
      .expect(403);
    expect(client.body.type).toBe(
      'https://api.quincaillerie.example/problemes/acces-refuse',
    );
  });

  it('400 avec le champ en cause pour un identifiant mal formé', async () => {
    const reponse = await request(app.getHttpServer())
      .get('/api/v1/paiements')
      .query({ commandeId: 'pas-un-uuid' })
      .set('X-Role', 'GERANT')
      .expect(400);

    expect(reponse.body.erreurs).toEqual([
      { champ: 'commandeId', message: 'commandeId must be a UUID' },
    ]);
  });

  it('readiness répond UP quand la base répond', async () => {
    const reponse = await request(app.getHttpServer())
      .get('/actuator/health/readiness')
      .expect(200);
    expect(reponse.body.status).toBe('ok');
  });

  it('la documentation OpenAPI décrit la route des paiements', async () => {
    const reponse = await request(app.getHttpServer())
      .get('/v3/api-docs')
      .expect(200);
    expect(Object.keys(reponse.body.paths)).toEqual(['/api/v1/paiements']);
  });
});

import { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

// Tests de bout en bout : l'application complète, interrogée en HTTP, sur un vrai PostgreSQL.
describe('Sondes de santé (e2e)', () => {
  let app: INestApplication<App>;

  // Une seule application pour tous les tests du fichier : démarrer Nest coûte du temps.
  beforeAll(async () => {
    app = await creerApplicationDeTest();
  });

  afterAll(async () => {
    await app.close();
  });

  it.each([
    '/actuator/health',
    '/actuator/health/liveness',
    '/actuator/health/readiness',
  ])('%s répond 200 avec status ok', async (chemin) => {
    const reponse = await request(app.getHttpServer()).get(chemin).expect(200);
    expect(reponse.body.status).toBe('ok');
  });

  it('readiness et la sonde générale vérifient la base, pas liveness', async () => {
    const pret = await request(app.getHttpServer()).get(
      '/actuator/health/readiness',
    );
    const vivant = await request(app.getHttpServer()).get(
      '/actuator/health/liveness',
    );

    expect(pret.body.details.db.status).toBe('up');
    expect(vivant.body.details).toEqual({});
  });

  it('les sondes ne sont pas sous le préfixe /api/v1', async () => {
    await request(app.getHttpServer())
      .get('/api/v1/actuator/health/liveness')
      .expect(404);
  });

  it('une route inconnue répond 404', async () => {
    await request(app.getHttpServer()).get('/api/v1/inexistant').expect(404);
  });
});

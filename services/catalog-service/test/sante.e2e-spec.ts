import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { AppModule } from '../src/app.module.js';
import { configurerApplication } from '../src/app.setup.js';

// Tests de bout en bout : l'application complète, interrogée en HTTP.
describe('Sondes de santé (e2e)', () => {
  let app: INestApplication<App>;

  // Une seule application pour tous les tests du fichier : démarrer Nest coûte du temps.
  beforeAll(async () => {
    const module = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    app = module.createNestApplication();
    configurerApplication(app);
    await app.init();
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

  it('les sondes ne sont pas sous le préfixe /api/v1', async () => {
    await request(app.getHttpServer())
      .get('/api/v1/actuator/health/liveness')
      .expect(404);
  });

  it('une route inconnue répond 404', async () => {
    await request(app.getHttpServer()).get('/api/v1/inexistant').expect(404);
  });
});

import { INestApplication } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import { App } from 'supertest/types.js';
import { inject } from 'vitest';
import { AppModule } from '../../src/app.module.js';
import { configurerApplication } from '../../src/app.setup.js';

/**
 * Crée l'application complète, connectée au PostgreSQL de test, configurée exactement
 * comme au démarrage réel (configurerApplication).
 */
export async function creerApplicationDeTest(): Promise<INestApplication<App>> {
  const base = inject('baseDeTest');
  process.env.CATALOG_DB_HOST = base.hote;
  process.env.CATALOG_DB_PORT = String(base.port);
  process.env.CATALOG_DB_NAME = base.nom;
  process.env.CATALOG_DB_USER = base.utilisateur;
  process.env.CATALOG_DB_PASSWORD = base.motDePasse;

  const module = await Test.createTestingModule({
    imports: [AppModule],
  }).compile();
  const app = module.createNestApplication<INestApplication<App>>();
  configurerApplication(app);
  await app.init();
  return app;
}

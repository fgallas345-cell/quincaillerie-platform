import { INestApplication, Type } from '@nestjs/common';
import { Test } from '@nestjs/testing';
import type { DestinationStream } from 'pino';
import { App } from 'supertest/types.js';
import { inject } from 'vitest';
import { modulesApplication } from '../../src/app.module.js';
import {
  configurerApplication,
  OPTIONS_CREATION,
} from '../../src/app.setup.js';
import { JournalisationModule } from '../../src/observabilite/journalisation.module.js';

/**
 * Crée l'application complète, connectée au PostgreSQL de test, avec les mêmes modules et
 * la même configuration qu'au démarrage réel (modulesApplication, configurerApplication).
 *
 * @param journal flux où écrire les logs, pour les tests qui les lisent ; sinon, les logs
 *                sont coupés (LOG_LEVEL=silent dans vitest.config.e2e.ts)
 * @param controleursEnPlus contrôleurs propres à un test (par exemple une route qui plante)
 */
export async function creerApplicationDeTest(
  journal?: DestinationStream,
  controleursEnPlus: Type[] = [],
): Promise<INestApplication<App>> {
  const base = inject('baseDeTest');
  process.env.CATALOG_DB_HOST = base.hote;
  process.env.CATALOG_DB_PORT = String(base.port);
  process.env.CATALOG_DB_NAME = base.nom;
  process.env.CATALOG_DB_USER = base.utilisateur;
  process.env.CATALOG_DB_PASSWORD = base.motDePasse;
  const rabbit = inject('rabbitmqDeTest');
  process.env.RABBITMQ_HOST = rabbit.hote;
  process.env.RABBITMQ_PORT = String(rabbit.port);
  process.env.RABBITMQ_USER = rabbit.utilisateur;
  process.env.RABBITMQ_PASSWORD = rabbit.motDePasse;
  // Relais plus rapide qu'en production : les tests attendent moins.
  process.env.OUTBOX_INTERVALLE_MS = '100';

  const journalisation =
    journal === undefined
      ? JournalisationModule.forRoot()
      : JournalisationModule.pourTests(journal);
  const module = await Test.createTestingModule({
    imports: modulesApplication(journalisation),
    controllers: controleursEnPlus,
  }).compile();
  const app = module.createNestApplication<INestApplication<App>>({
    ...OPTIONS_CREATION,
    bufferLogs: true,
  });
  configurerApplication(app);
  await app.init();
  return app;
}

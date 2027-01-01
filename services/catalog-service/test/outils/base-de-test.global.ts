import {
  PostgreSqlContainer,
  StartedPostgreSqlContainer,
} from '@testcontainers/postgresql';
import { DataSource } from 'typeorm';
import type { TestProject } from 'vitest/node';
import { ConfigBaseDeDonnees } from '../../src/config/base-de-donnees.js';
import { creerOptionsBase } from '../../src/base-de-donnees/options.js';

/**
 * Exécuté UNE fois avant tous les tests de bout en bout (globalSetup de Vitest) :
 * démarre un vrai PostgreSQL dans Docker, même image qu'en local, et applique les
 * migrations une seule fois. Les fichiers de test, lancés en parallèle, n'ont plus qu'à
 * s'y connecter.
 */
let conteneur: StartedPostgreSqlContainer | undefined;

export async function setup(projet: TestProject): Promise<void> {
  conteneur = await new PostgreSqlContainer('postgres:18.7-alpine').start();
  const config: ConfigBaseDeDonnees = {
    hote: conteneur.getHost(),
    port: conteneur.getPort(),
    nom: conteneur.getDatabase(),
    utilisateur: conteneur.getUsername(),
    motDePasse: conteneur.getPassword(),
  };

  const source = new DataSource({
    ...creerOptionsBase(config),
    migrationsRun: false,
  });
  await source.initialize();
  await source.runMigrations();
  await source.destroy();

  // Transmet la connexion aux fichiers de test (ils tournent dans d'autres processus).
  projet.provide('baseDeTest', config);
}

export async function teardown(): Promise<void> {
  await conteneur?.stop();
}

declare module 'vitest' {
  export interface ProvidedContext {
    baseDeTest: ConfigBaseDeDonnees;
  }
}

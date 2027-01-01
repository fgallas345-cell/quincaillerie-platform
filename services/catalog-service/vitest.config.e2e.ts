import { defineConfig } from 'vitest/config';

export default defineConfig({
  resolve: { tsconfigPaths: true },
  test: {
    globals: true,
    root: './',
    include: ['**/*.e2e-spec.ts'],
    // Démarre PostgreSQL (Testcontainers) une fois pour tous les tests de bout en bout.
    globalSetup: ['./test/outils/base-de-test.global.ts'],
    // Le premier lancement télécharge l'image PostgreSQL : on laisse le temps.
    hookTimeout: 120_000,
    testTimeout: 30_000,
    // Logs coupés pendant les tests (sinon des centaines de lignes JSON). Les tests qui
    // vérifient les logs les écrivent dans un flux en mémoire.
    env: { LOG_LEVEL: 'silent' },
  },
});

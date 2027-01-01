import { defineConfig } from 'vitest/config';

export default defineConfig({
  resolve: { tsconfigPaths: true },
  test: {
    globals: true,
    root: './',
    include: ['**/*.e2e-spec.ts'],
    // Démarre PostgreSQL et RabbitMQ (Testcontainers) une fois pour tous les tests.
    globalSetup: ['./test/outils/base-de-test.global.ts'],
    // Le premier lancement télécharge l'image PostgreSQL : on laisse le temps.
    hookTimeout: 120_000,
    testTimeout: 30_000,
    // Logs coupés pendant les tests (sinon des centaines de lignes JSON). Les tests qui
    // vérifient les logs les écrivent dans un flux en mémoire.
    env: { LOG_LEVEL: 'silent' },
    // Couverture (npm run test:e2e:cov) : mesurée sur les tests de bout en bout, qui
    // exercent les règles métier de la requête HTTP jusqu'à la base.
    coverage: {
      provider: 'v8',
      // « Code métier » (cahier des charges : 80 %) : le catalogue, ses erreurs et le
      // contrôle d'accès. La configuration, la journalisation et main.ts n'y sont pas,
      // comme dans order-service.
      include: [
        'src/catalogue/**',
        'src/erreurs/**',
        'src/securite/**',
        'src/messagerie/**',
      ],
      exclude: ['**/*.spec.ts'],
      reporter: ['text-summary', 'html', 'json-summary'],
      reportsDirectory: './coverage',
      thresholds: { lines: 80 },
    },
  },
});

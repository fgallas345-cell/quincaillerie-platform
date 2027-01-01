import { defineConfig } from 'vitest/config';

export default defineConfig({
  resolve: { tsconfigPaths: true },
  test: {
    globals: true,
    root: './',
    include: ['**/*.e2e-spec.ts'],
    // Démarre PostgreSQL et RabbitMQ (Testcontainers) une fois pour tous les tests.
    globalSetup: ['./test/outils/environnement-de-test.global.ts'],
    hookTimeout: 180_000,
    testTimeout: 30_000,
    // Les fichiers de test un par un : chacun démarre une application qui écoute LA file
    // payment-service.evenements. En parallèle, l'application d'un fichier traiterait les
    // messages d'un autre, et les tests deviendraient imprévisibles.
    fileParallelism: false,
    env: { LOG_LEVEL: 'silent' },
    coverage: {
      provider: 'v8',
      // « Code métier » (cahier des charges : 80 %) : paiements, messagerie, erreurs et
      // contrôle d'accès. Configuration, journalisation et main.ts n'y sont pas.
      include: ['src/paiements/**', 'src/messagerie/**', 'src/erreurs/**', 'src/securite/**'],
      exclude: ['**/*.spec.ts'],
      reporter: ['text-summary', 'html', 'json-summary'],
      reportsDirectory: './coverage',
      thresholds: { lines: 80 },
    },
  },
});

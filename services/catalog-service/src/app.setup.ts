import { INestApplication, RequestMethod } from '@nestjs/common';

/**
 * Réglages communs de l'application, appliqués au démarrage ET dans les tests de bout en
 * bout : les tests vérifient exactement l'application qui tournera.
 */
export function configurerApplication(app: INestApplication): void {
  // Toutes les routes métier commencent par /api/v1, comme dans order-service.
  // Les sondes de santé restent à la racine, aux mêmes adresses que Spring Boot :
  // Docker Compose et Kubernetes traitent tous les services de la même façon.
  app.setGlobalPrefix('api/v1', {
    exclude: [
      { path: 'actuator/health', method: RequestMethod.GET },
      { path: 'actuator/health/liveness', method: RequestMethod.GET },
      { path: 'actuator/health/readiness', method: RequestMethod.GET },
    ],
  });

  // À la réception de SIGTERM (docker stop, Kubernetes), Nest ferme proprement les
  // modules (connexions à la base, etc.) au lieu d'être coupé net.
  app.enableShutdownHooks();
}

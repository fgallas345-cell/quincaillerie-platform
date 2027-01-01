import {
  INestApplication,
  RequestMethod,
  ValidationPipe,
} from '@nestjs/common';
import { Logger } from 'nestjs-pino';
import { configurerOpenApi } from './documentation/openapi.js';
import { FiltreProblemes } from './erreurs/filtre-problemes.js';
import { erreurDeValidation } from './erreurs/validation.js';

/**
 * Réglages communs de l'application, appliqués au démarrage ET dans les tests de bout en
 * bout (mêmes choix que catalog-service). Pas de corps de requête ici : l'API est en lecture
 * seule, le contrôle UTF-8 et la limite de taille de catalog-service n'ont rien à protéger.
 */
export function configurerApplication(app: INestApplication): void {
  // Tous les logs de Nest passent par pino : JSON ECS avec correlationId.
  app.useLogger(app.get(Logger));

  // Ne pas annoncer « X-Powered-By: Express » : une information gratuite pour un attaquant.
  app.getHttpAdapter().getInstance().disable('x-powered-by');

  // Routes métier sous /api/v1 ; sondes de santé à la racine, comme Spring Boot.
  app.setGlobalPrefix('api/v1', {
    exclude: [
      { path: 'actuator/health', method: RequestMethod.GET },
      { path: 'actuator/health/liveness', method: RequestMethod.GET },
      { path: 'actuator/health/readiness', method: RequestMethod.GET },
    ],
  });

  // Validation de tout ce qui entre (paramètres d'URL), champ inconnu refusé (400).
  app.useGlobalPipes(
    new ValidationPipe({
      transform: true,
      whitelist: true,
      forbidNonWhitelisted: true,
      exceptionFactory: erreurDeValidation,
    }),
  );

  // Toute erreur, prévue ou non, répond au format Problem Details (RFC 9457).
  app.useGlobalFilters(new FiltreProblemes());

  // Documentation : /v3/api-docs (JSON) et /swagger-ui (interface web).
  configurerOpenApi(app);

  // SIGTERM (docker stop) : Nest ferme proprement RabbitMQ, le relais et la base.
  app.enableShutdownHooks();
}

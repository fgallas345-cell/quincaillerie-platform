import {
  INestApplication,
  NestApplicationOptions,
  RequestMethod,
  ValidationPipe,
} from '@nestjs/common';
import type { NestExpressApplication } from '@nestjs/platform-express';
import { Logger } from 'nestjs-pino';
import { configurerOpenApi } from './documentation/openapi.js';
import { FiltreProblemes } from './erreurs/filtre-problemes.js';
import { erreurDeValidation } from './erreurs/validation.js';
import { IntercepteurUtf8 } from './securite/utf8.js';

/**
 * Options de CRÉATION de l'application, partagées par main.ts et les tests.
 * rawBody : Nest garde les octets reçus (req.rawBody), pour vérifier l'UTF-8.
 */
export const OPTIONS_CREATION: NestApplicationOptions = {
  rawBody: true,
};

/**
 * Réglages communs de l'application, appliqués au démarrage ET dans les tests de bout en
 * bout : les tests vérifient exactement l'application qui tournera.
 */
export function configurerApplication(app: INestApplication): void {
  // Tous les logs de Nest passent par pino : JSON ECS avec correlationId.
  app.useLogger(app.get(Logger));

  // Express annonce « X-Powered-By: Express » dans chaque réponse : une information
  // gratuite pour qui cherche une faille connue de cette technologie. On la retire.
  app.getHttpAdapter().getInstance().disable('x-powered-by');

  // Corps JSON : 100 Ko au plus (une création de produit pèse moins de 3 Ko ; un corps
  // énorme ne sert qu'à saturer le service). Réponse 413 au-delà.
  (app as NestExpressApplication).useBodyParser('json', { limit: '100kb' });

  // Corps en UTF-8 obligatoire : refus (400) plutôt que corruption silencieuse.
  app.useGlobalInterceptors(new IntercepteurUtf8());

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

  // Validation de TOUT ce qui entre (corps, paramètres d'URL) avec les décorateurs des DTO.
  app.useGlobalPipes(
    new ValidationPipe({
      // Convertit le JSON et les paramètres d'URL en instances des DTO (texte → nombre...).
      transform: true,
      // Retire tout champ non décrit dans le DTO...
      whitelist: true,
      // ...et refuse même la requête (400) : une faute de frappe (« prixx ») ne doit pas
      // être ignorée en silence, le gérant croirait avoir modifié le prix.
      forbidNonWhitelisted: true,
      // Erreur au format Problem Details, avec la liste { champ, message }.
      exceptionFactory: erreurDeValidation,
    }),
  );

  // Toute erreur, prévue ou non, répond au format Problem Details (RFC 9457).
  app.useGlobalFilters(new FiltreProblemes());

  // Documentation : /v3/api-docs (JSON) et /swagger-ui (interface web).
  configurerOpenApi(app);

  // À la réception de SIGTERM (docker stop, Kubernetes), Nest ferme proprement les
  // modules (connexions à la base, etc.) au lieu d'être coupé net.
  app.enableShutdownHooks();
}

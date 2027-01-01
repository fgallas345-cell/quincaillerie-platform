import type { IncomingMessage, ServerResponse } from 'node:http';
import { ecsFormat } from '@elastic/ecs-pino-format';
import type { Params } from 'nestjs-pino';
import type { DestinationStream } from 'pino';
import { choisirCorrelationId, EN_TETE_CORRELATION } from './correlation.js';

/**
 * Format des logs :
 * - « ecs » (par défaut, comme en production) : une ligne = un objet JSON au format
 *   Elastic Common Schema, avec les mêmes noms de champs qu'order-service
 *   (@timestamp, log.level, message, service.name, correlationId). Grafana peut chercher
 *   dans les logs des deux services avec la même requête.
 * - « texte » : lisible à l'œil, pour le développement (LOG_FORMAT=texte).
 */
export type FormatJournal = 'ecs' | 'texte';

export interface OptionsJournal {
  format: FormatJournal;
  niveau: string;
  /** Pour les tests : écrire dans un flux en mémoire au lieu de la sortie standard. */
  destination?: DestinationStream;
}

export function lireOptionsJournal(env: NodeJS.ProcessEnv): OptionsJournal {
  const format = env.LOG_FORMAT ?? 'ecs';
  if (format !== 'ecs' && format !== 'texte') {
    throw new Error(
      `LOG_FORMAT invalide : « ${format} » (ecs ou texte attendu)`,
    );
  }
  return { format, niveau: env.LOG_LEVEL ?? 'info' };
}

/** Réglages de nestjs-pino (pino + pino-http). */
export function creerParametresJournal(options: OptionsJournal): Params {
  const presentation =
    options.format === 'ecs'
      ? ecsFormat({
          serviceName: 'catalog-service',
          // Transforme les erreurs et les requêtes HTTP en champs ECS (error.*, http.*).
          convertErr: true,
          convertReqRes: true,
          // Pas d'agent Elastic APM dans ce projet (les traces passeront par OpenTelemetry).
          apmIntegration: false,
        })
      : {
          transport: {
            target: 'pino-pretty',
            options: { singleLine: true, translateTime: 'SYS:HH:MM:ss.l' },
          },
        };

  const pinoHttp = {
    ...presentation,
    level: options.niveau,
    // L'identifiant de chaque requête EST le correlationId : pino-http l'ajoute à toutes
    // les lignes de log écrites pendant cette requête, même depuis les services.
    genReqId: (requete: IncomingMessage, reponse: ServerResponse) => {
      const id = choisirCorrelationId(requete.headers['x-correlation-id']);
      reponse.setHeader(EN_TETE_CORRELATION, id);
      return id;
    },
    customAttributeKeys: { reqId: 'correlationId' },
    // Dans les logs du code, seul le correlationId de la requête est ajouté, pas toute
    // la requête HTTP (qui n'apparaît que dans la ligne « request completed »).
    quietReqLogger: true,
    autoLogging: {
      // Les sondes de santé sont appelées toutes les 10 s : les journaliser noierait le reste.
      ignore: (requete: IncomingMessage) =>
        requete.url?.startsWith('/actuator/') ?? false,
    },
    // Jamais de jeton ni de cookie dans les logs (cahier des charges).
    redact: {
      paths: ['req.headers.authorization', 'req.headers.cookie'],
      censor: '[masqué]',
    },
  };

  return {
    pinoHttp: options.destination ? [pinoHttp, options.destination] : pinoHttp,
  } as Params;
}

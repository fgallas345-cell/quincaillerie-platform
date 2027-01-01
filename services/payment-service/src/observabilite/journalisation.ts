import type { IncomingMessage, ServerResponse } from 'node:http';
import type { LoggerService } from '@nestjs/common';
import { ecsFormat } from '@elastic/ecs-pino-format';
import type { Params } from 'nestjs-pino';
import { pino, type DestinationStream, type Logger } from 'pino';
import { choisirCorrelationId, EN_TETE_CORRELATION } from './correlation.js';

/**
 * Format des logs :
 * - « ecs » (par défaut, comme en production) : une ligne = un objet JSON au format
 *   Elastic Common Schema, avec les mêmes noms de champs que les autres services
 *   (@timestamp, log.level, message, service.name, correlationId). Grafana peut chercher
 *   dans les logs de tous les services avec la même requête.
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

/** Présentation des logs (ECS ou texte), commune à l'application et au démarrage. */
export function presentationJournal(format: FormatJournal) {
  return format === 'ecs'
    ? ecsFormat({
        serviceName: 'payment-service',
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
}

/**
 * Journal utilisable AVANT que Nest soit démarré : si le démarrage échoue (base
 * injoignable, configuration invalide), l'erreur sort quand même en JSON ECS, et non dans
 * le format coloré par défaut de Nest, illisible pour les outils de logs.
 */
export function creerJournalDeDemarrage(env: NodeJS.ProcessEnv): Logger {
  let options: OptionsJournal;
  try {
    options = lireOptionsJournal(env);
  } catch {
    // LOG_FORMAT lui-même invalide : on journalise quand même, au format par défaut.
    options = { format: 'ecs', niveau: 'info' };
  }
  return pino({
    ...presentationJournal(options.format),
    level: options.niveau,
  });
}

/**
 * Adapte le journal de démarrage à l'interface de logger de Nest, pour que les logs écrits
 * pendant la création de l'application (modules initialisés, échec de connexion...) sortent
 * en JSON. Une fois l'application créée, configurerApplication passe au logger complet de
 * nestjs-pino, qui ajoute le correlationId des requêtes.
 */
export class JournalNestDeDemarrage implements LoggerService {
  constructor(private readonly journal: Logger) {}

  log(message: unknown, contexte?: string): void {
    this.journal.info({ context: contexte }, String(message));
  }
  warn(message: unknown, contexte?: string): void {
    this.journal.warn({ context: contexte }, String(message));
  }
  debug(message: unknown, contexte?: string): void {
    this.journal.debug({ context: contexte }, String(message));
  }
  verbose(message: unknown, contexte?: string): void {
    this.journal.trace({ context: contexte }, String(message));
  }
  error(message: unknown, trace?: string, contexte?: string): void {
    this.journal.error({ context: contexte, trace }, String(message));
  }
  fatal(message: unknown, contexte?: string): void {
    this.journal.fatal({ context: contexte }, String(message));
  }
}

/** Réglages de nestjs-pino (pino + pino-http). */
export function creerParametresJournal(options: OptionsJournal): Params {
  const pinoHttp = {
    ...presentationJournal(options.format),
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

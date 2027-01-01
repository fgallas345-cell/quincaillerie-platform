import type { Options } from 'amqplib';
import { lirePortVariable } from './port.js';

/** Connexion à RabbitMQ et nom de la file écoutée par payment-service. */
export interface ConfigRabbitmq {
  /**
   * Forme objet, et non une URL « amqp://utilisateur:motdepasse@hôte » : un mot de passe
   * contenant « @ », « / » ou un accent n'a pas à être encodé, et il n'apparaît jamais dans
   * une adresse qu'on pourrait journaliser par erreur.
   */
  readonly connexion: Options.Connect;
  /** Pour les logs : l'adresse, sans l'utilisateur ni le mot de passe. */
  readonly adresse: string;
  readonly file: string;
  /** Messages confiés d'avance au service (prefetch), traités en parallèle. */
  readonly prefetch: number;
  /** Nouvelles tentatives espacées avant la file morte (ADR-0010). */
  readonly tentativesMax: number;
}

/**
 * Mêmes variables et mêmes valeurs par défaut que les services Spring Boot (.env.example).
 * Dans Docker Compose : RABBITMQ_HOST=rabbitmq.
 */
export function lireConfigRabbitmq(env: NodeJS.ProcessEnv): ConfigRabbitmq {
  const hote = env.RABBITMQ_HOST || 'localhost';
  const port = lirePortVariable(env, 'RABBITMQ_PORT', 5672);
  return {
    connexion: {
      protocol: 'amqp',
      hostname: hote,
      port,
      username: env.RABBITMQ_USER || 'quincaillerie',
      password: env.RABBITMQ_PASSWORD || 'change-me',
      // Signe de vie toutes les 30 s : une connexion coupée sans prévenir (câble, pare-feu)
      // est détectée, puis rétablie par la reprise automatique.
      heartbeat: 30,
    },
    adresse: `${hote}:${port}`,
    file: env.PAYMENT_FILE_EVENEMENTS || 'payment-service.evenements',
    prefetch: 10,
    tentativesMax: lireEntier(env, 'PAYMENT_TENTATIVES_MAX', 5),
  };
}

function lireEntier(
  env: NodeJS.ProcessEnv,
  nom: string,
  defaut: number,
): number {
  const valeur = env[nom];
  if (valeur === undefined || valeur === '') {
    return defaut;
  }
  const entier = Number(valeur);
  if (!Number.isInteger(entier) || entier < 0) {
    throw new Error(`${nom} invalide : « ${valeur} » (entier positif attendu)`);
  }
  return entier;
}

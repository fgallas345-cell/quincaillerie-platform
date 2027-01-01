import type { Options } from 'amqplib';
import { lirePortVariable } from './port.js';

/** Connexion à RabbitMQ (catalog-service publie seulement, il ne consomme rien). */
export interface ConfigRabbitmq {
  /** Forme objet, pas d'URL : le mot de passe n'a pas à être encodé ni ne peut fuiter. */
  readonly connexion: Options.Connect;
  /** Pour les logs : l'adresse, sans l'utilisateur ni le mot de passe. */
  readonly adresse: string;
}

/** Mêmes variables et valeurs par défaut que les autres services (.env.example). */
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
      heartbeat: 30,
    },
    adresse: `${hote}:${port}`,
  };
}

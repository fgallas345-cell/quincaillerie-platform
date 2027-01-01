import { lirePortVariable } from './port.js';

/** Connexion à la base PostgreSQL de payment-service. */
export interface ConfigBaseDeDonnees {
  readonly hote: string;
  readonly port: number;
  readonly nom: string;
  readonly utilisateur: string;
  readonly motDePasse: string;
}

/**
 * Lit la connexion à la base dans l'environnement. Les valeurs par défaut sont celles de
 * .env.example, pour lancer le service en local sans rien régler. Dans Docker, les vraies
 * valeurs arrivent par les variables d'environnement, comme pour les autres services.
 */
export function lireConfigBaseDeDonnees(
  env: NodeJS.ProcessEnv,
): ConfigBaseDeDonnees {
  return {
    hote: env.PAYMENT_DB_HOST || 'localhost',
    port: lirePortVariable(env, 'PAYMENT_DB_PORT', 5436),
    nom: env.PAYMENT_DB_NAME || 'payment_db',
    utilisateur: env.PAYMENT_DB_USER || 'payment_user',
    motDePasse: env.PAYMENT_DB_PASSWORD || 'change-me',
  };
}

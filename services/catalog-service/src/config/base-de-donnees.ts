import { lirePortVariable } from './port.js';

/** Connexion à la base PostgreSQL de catalog-service. */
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
 * valeurs arrivent par les variables d'environnement, comme pour order-service.
 */
export function lireConfigBaseDeDonnees(
  env: NodeJS.ProcessEnv,
): ConfigBaseDeDonnees {
  return {
    hote: env.CATALOG_DB_HOST || 'localhost',
    port: lirePortVariable(env, 'CATALOG_DB_PORT', 5434),
    nom: env.CATALOG_DB_NAME || 'catalog_db',
    utilisateur: env.CATALOG_DB_USER || 'catalog_user',
    motDePasse: env.CATALOG_DB_PASSWORD || 'change-me',
  };
}

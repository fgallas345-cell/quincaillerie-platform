import { DataSourceOptions } from 'typeorm';
import { ConfigBaseDeDonnees } from '../config/base-de-donnees.js';
import { EvenementTraite } from '../messagerie/evenement-traite.entity.js';
import { MessageSortant } from '../messagerie/message-sortant.entity.js';
import { Paiement } from '../paiements/paiement.entity.js';
import { Remboursement } from '../paiements/remboursement.entity.js';
import { CreerPaiements1798790400000 } from './migrations/1798790400000-creer-paiements.js';

/** Entités et migrations listées explicitement : rien n'est chargé par hasard. */
export const ENTITES = [
  Paiement,
  Remboursement,
  EvenementTraite,
  MessageSortant,
];
export const MIGRATIONS = [CreerPaiements1798790400000];

/**
 * Options de connexion TypeORM, partagées par l'application, les tests et la ligne de
 * commande des migrations (mêmes choix que catalog-service).
 */
export function creerOptionsBase(
  config: ConfigBaseDeDonnees,
): DataSourceOptions {
  return {
    type: 'postgres',
    host: config.hote,
    port: config.port,
    database: config.nom,
    username: config.utilisateur,
    password: config.motDePasse,
    entities: ENTITES,
    migrations: MIGRATIONS,
    // JAMAIS de synchronize : le schéma ne change que par des migrations relues.
    synchronize: false,
    // Les migrations s'appliquent au démarrage, comme Flyway dans les services Spring Boot.
    migrationsRun: true,
    migrationsTransactionMode: 'each',
    migrationsTableName: 'historique_migrations',
    applicationName: 'payment-service',
    logging: ['schema', 'migration', 'error', 'warn'],
  };
}

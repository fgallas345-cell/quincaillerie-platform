import { DataSourceOptions } from 'typeorm';
import { Categorie } from '../catalogue/categorie.entity.js';
import { Produit } from '../catalogue/produit.entity.js';
import { ConfigBaseDeDonnees } from '../config/base-de-donnees.js';
import { CreerCatalogue1798761600000 } from './migrations/1798761600000-creer-catalogue.js';
import { AjouterCategories1798765200000 } from './migrations/1798765200000-ajouter-categories.js';
import { TrierLesNomsEnFrancais1798768800000 } from './migrations/1798768800000-trier-les-noms-en-francais.js';
import { CreerOutbox1798772400000 } from './migrations/1798772400000-creer-outbox.js';
import { MessageSortant } from '../messagerie/message-sortant.entity.js';

/** Entités et migrations listées explicitement : rien n'est chargé par hasard. */
export const ENTITES = [Categorie, Produit, MessageSortant];
export const MIGRATIONS = [
  CreerCatalogue1798761600000,
  AjouterCategories1798765200000,
  TrierLesNomsEnFrancais1798768800000,
  CreerOutbox1798772400000,
];

/**
 * Options de connexion TypeORM, partagées par l'application, les tests et la ligne de
 * commande des migrations.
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
    // JAMAIS de synchronize : TypeORM modifierait le schéma lui-même, sans trace ni
    // relecture (l'équivalent du ddl-auto: update interdit dans order-service).
    synchronize: false,
    // Les migrations s'appliquent au démarrage, comme Flyway dans order-service.
    migrationsRun: true,
    // Chaque migration dans sa propre transaction : si la 3e échoue, les 2 premières
    // restent appliquées et la 3e est entièrement annulée.
    migrationsTransactionMode: 'each',
    // Nom de la table qui trace les migrations appliquées.
    migrationsTableName: 'historique_migrations',
    applicationName: 'catalog-service',
    // Journalise les migrations et les erreurs SQL, pas chaque requête. En TypeORM 1.x,
    // « Migration … executed successfully » est émis au niveau « schema » ; « migration »
    // ne couvre que les échecs. synchronize étant désactivé, « schema » ne montre rien d'autre.
    logging: ['schema', 'migration', 'error', 'warn'],
  };
}

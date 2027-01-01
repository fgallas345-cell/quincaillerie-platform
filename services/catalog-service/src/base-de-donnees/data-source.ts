import { DataSource } from 'typeorm';
import { lireConfigBaseDeDonnees } from '../config/base-de-donnees.js';
import { creerOptionsBase } from './options.js';

/**
 * Connexion utilisée par la ligne de commande TypeORM (voir les scripts « migration:* »
 * du package.json), avec exactement les mêmes options que l'application.
 */
export default new DataSource({
  ...creerOptionsBase(lireConfigBaseDeDonnees(process.env)),
  migrationsRun: false,
});

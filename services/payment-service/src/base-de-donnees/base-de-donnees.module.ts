import { Module } from '@nestjs/common';
import { TypeOrmModule } from '@nestjs/typeorm';
import { lireConfigBaseDeDonnees } from '../config/base-de-donnees.js';
import { creerOptionsBase } from './options.js';

/**
 * Connexion à PostgreSQL. `forRootAsync` lit l'environnement au moment où l'application
 * démarre (et non au chargement du fichier) : les tests peuvent fixer les variables
 * avant de créer l'application.
 */
@Module({
  imports: [
    TypeOrmModule.forRootAsync({
      useFactory: () => ({
        ...creerOptionsBase(lireConfigBaseDeDonnees(process.env)),
        // Au démarrage, une base injoignable fait échouer tout de suite, au lieu de
        // réessayer 9 fois en silence (réglage par défaut de @nestjs/typeorm).
        retryAttempts: 0,
      }),
    }),
  ],
})
export class BaseDeDonneesModule {}

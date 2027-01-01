import { DynamicModule, Module } from '@nestjs/common';
import { BaseDeDonneesModule } from './base-de-donnees/base-de-donnees.module.js';
import { CatalogueModule } from './catalogue/catalogue.module.js';
import { JournalisationModule } from './observabilite/journalisation.module.js';
import { SanteModule } from './sante/sante.module.js';

/**
 * Les modules de l'application, décrits une seule fois. Les tests appellent cette même
 * fonction avec une journalisation vers un flux en mémoire : ils testent la même
 * application, seule la destination des logs change.
 */
export function modulesApplication(
  journalisation: DynamicModule = JournalisationModule.forRoot(),
) {
  return [journalisation, BaseDeDonneesModule, SanteModule, CatalogueModule];
}

/** Module racine : il assemble les modules de fonctionnalités du service. */
@Module({ imports: modulesApplication() })
export class AppModule {}

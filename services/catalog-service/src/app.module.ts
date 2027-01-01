import { Module } from '@nestjs/common';
import { BaseDeDonneesModule } from './base-de-donnees/base-de-donnees.module.js';
import { CatalogueModule } from './catalogue/catalogue.module.js';
import { SanteModule } from './sante/sante.module.js';

/** Module racine : il assemble les modules de fonctionnalités du service. */
@Module({
  imports: [BaseDeDonneesModule, SanteModule, CatalogueModule],
})
export class AppModule {}

import { Module } from '@nestjs/common';
import { SanteModule } from './sante/sante.module.js';

/** Module racine : il assemble les modules de fonctionnalités du service. */
@Module({
  imports: [SanteModule],
})
export class AppModule {}

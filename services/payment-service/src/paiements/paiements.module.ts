import { Module } from '@nestjs/common';
import { MessagerieModule } from '../messagerie/messagerie.module.js';
import { ConsommateurPaiements } from './consommateur-paiements.js';
import { PaiementsController } from './paiements.controller.js';
import { PaiementsService } from './paiements.service.js';

@Module({
  imports: [MessagerieModule],
  controllers: [PaiementsController],
  providers: [PaiementsService, ConsommateurPaiements],
})
export class PaiementsModule {}

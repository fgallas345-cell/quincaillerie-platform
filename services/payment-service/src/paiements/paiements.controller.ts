import { Controller, Get, Query } from '@nestjs/common';
import { ApiOkResponse, ApiOperation, ApiTags } from '@nestjs/swagger';
import { ApiProblemes, ApiRoleGerant } from '../documentation/openapi.js';
import { RoleRequis } from '../securite/role.js';
import { PaiementsService } from './paiements.service.js';
import { RecherchePaiementsDto } from './recherche-paiements.dto.js';
import { PaiementVue } from './vues.js';

/**
 * Lecture seule : les paiements se créent uniquement par les événements de la saga (décision
 * « paiement automatique » : aucune route de paiement côté client).
 */
@ApiTags('Paiements')
@Controller('paiements')
export class PaiementsController {
  constructor(private readonly paiements: PaiementsService) {}

  @Get()
  @RoleRequis('GERANT')
  @ApiRoleGerant()
  @ApiOperation({
    summary: 'Paiements d’une commande, avec leur remboursement éventuel',
  })
  @ApiOkResponse({ type: [PaiementVue] })
  @ApiProblemes(400, 401, 403)
  async lister(
    @Query() recherche: RecherchePaiementsDto,
  ): Promise<PaiementVue[]> {
    const lignes = await this.paiements.lister(recherche.commandeId);
    return lignes.map(({ paiement, remboursement }) =>
      PaiementVue.de(paiement, remboursement),
    );
  }
}

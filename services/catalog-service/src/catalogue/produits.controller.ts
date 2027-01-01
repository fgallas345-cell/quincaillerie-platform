import { randomUUID } from 'node:crypto';
import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Query,
  Req,
  Res,
} from '@nestjs/common';
import {
  ApiCreatedResponse,
  ApiOkResponse,
  ApiOperation,
  ApiTags,
} from '@nestjs/swagger';
import type { Request, Response } from 'express';
import { ApiProblemes, ApiRoleGerant } from '../documentation/openapi.js';
import { ErreurMetier } from '../erreurs/erreur-metier.js';
import { aLeRole, RoleRequis } from '../securite/role.js';
import {
  CreerProduitDto,
  ModifierProduitDto,
} from './dto/produit-ecriture.dto.js';
import { RechercheProduitsDto } from './dto/recherche-produits.dto.js';
import { ProduitsService } from './produits.service.js';
import { Page, PageProduits, ProduitVue } from './vues.js';

/**
 * API des produits. Lecture publique (cahier des charges : le catalogue est public),
 * écriture réservée au gérant. Aucune règle métier ici : le contrôleur traduit HTTP en
 * appels au service. Les décorateurs @Api… ne changent pas le comportement : ils
 * alimentent la documentation OpenAPI.
 */
@ApiTags('Produits')
@Controller('produits')
export class ProduitsController {
  constructor(private readonly service: ProduitsService) {}

  @Get()
  @ApiOperation({
    summary: 'Rechercher des produits',
    description:
      'Par nom et catégorie, 20 par page (EF-01). Avec ids : plusieurs produits en un appel, désactivés compris.',
  })
  @ApiOkResponse({ type: PageProduits })
  @ApiProblemes(400, 403)
  rechercher(
    @Query() criteres: RechercheProduitsDto,
    @Req() requete: Request,
  ): Promise<Page<ProduitVue>> {
    const inclureInactifs = criteres.inclureInactifs === true;
    if (inclureInactifs && !aLeRole(requete, 'GERANT')) {
      throw ErreurMetier.accesRefuse(
        'Seul le gérant peut voir les produits désactivés.',
      );
    }
    return this.service.rechercher(criteres, inclureInactifs);
  }

  /** ParseUUIDPipe : un identifiant mal formé donne 400, pas une erreur de la base. */
  @Get(':id')
  @ApiOperation({ summary: 'Lire un produit' })
  @ApiOkResponse({ type: ProduitVue })
  @ApiProblemes(400, 404)
  trouver(@Param('id', ParseUUIDPipe) id: string): Promise<ProduitVue> {
    return this.service.trouver(id);
  }

  /** 201 Created et l'en-tête Location : l'adresse du produit créé. */
  @Post()
  @RoleRequis('GERANT')
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({ summary: 'Créer un produit (gérant)' })
  @ApiRoleGerant()
  @ApiCreatedResponse({ type: ProduitVue, description: 'Produit créé' })
  @ApiProblemes(400, 401, 403, 409)
  async creer(
    @Body() demande: CreerProduitDto,
    @Req() requete: Request,
    @Res({ passthrough: true }) reponse: Response,
  ): Promise<ProduitVue> {
    const produit = await this.service.creer(demande, correlationIdDe(requete));
    reponse.location(`${requete.baseUrl}${requete.path}/${produit.id}`);
    return produit;
  }

  @Patch(':id')
  @RoleRequis('GERANT')
  @ApiOperation({
    summary: 'Modifier ou désactiver un produit (gérant)',
    description:
      'Seuls les champs envoyés changent. 409 si la version envoyée n’est plus la version actuelle.',
  })
  @ApiRoleGerant()
  @ApiOkResponse({ type: ProduitVue })
  @ApiProblemes(400, 401, 403, 404, 409)
  modifier(
    @Param('id', ParseUUIDPipe) id: string,
    @Body() demande: ModifierProduitDto,
  ): Promise<ProduitVue> {
    return this.service.modifier(id, demande);
  }
}

/**
 * Le correlationId de la requête : pino-http le range dans requete.id (genReqId de
 * journalisation.ts, toujours un texte). Par prudence, un identifiant neuf sinon : le contrat
 * de l'événement l'exige.
 */
function correlationIdDe(requete: Request): string {
  return typeof requete.id === 'string' ? requete.id : randomUUID();
}

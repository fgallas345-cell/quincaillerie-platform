import {
  Body,
  Controller,
  ForbiddenException,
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
import type { Request, Response } from 'express';
import { aLeRole, RoleRequis } from '../securite/role.js';
import {
  CreerProduitDto,
  ModifierProduitDto,
} from './dto/produit-ecriture.dto.js';
import { RechercheProduitsDto } from './dto/recherche-produits.dto.js';
import { ProduitsService } from './produits.service.js';
import { Page, ProduitVue } from './vues.js';

/**
 * API des produits. Lecture publique (cahier des charges : le catalogue est public),
 * écriture réservée au gérant. Aucune règle métier ici : le contrôleur traduit HTTP en
 * appels au service.
 */
@Controller('produits')
export class ProduitsController {
  constructor(private readonly service: ProduitsService) {}

  @Get()
  rechercher(
    @Query() criteres: RechercheProduitsDto,
    @Req() requete: Request,
  ): Promise<Page<ProduitVue>> {
    const inclureInactifs = criteres.inclureInactifs === true;
    if (inclureInactifs && !aLeRole(requete, 'GERANT')) {
      throw new ForbiddenException(
        'Seul le gérant peut voir les produits désactivés.',
      );
    }
    return this.service.rechercher(criteres, inclureInactifs);
  }

  /** ParseUUIDPipe : un identifiant mal formé donne 400, pas une erreur de la base. */
  @Get(':id')
  trouver(@Param('id', ParseUUIDPipe) id: string): Promise<ProduitVue> {
    return this.service.trouver(id);
  }

  /** 201 Created et l'en-tête Location : l'adresse du produit créé. */
  @Post()
  @RoleRequis('GERANT')
  @HttpCode(HttpStatus.CREATED)
  async creer(
    @Body() demande: CreerProduitDto,
    @Req() requete: Request,
    @Res({ passthrough: true }) reponse: Response,
  ): Promise<ProduitVue> {
    const produit = await this.service.creer(demande);
    reponse.location(`${requete.baseUrl}${requete.path}/${produit.id}`);
    return produit;
  }

  @Patch(':id')
  @RoleRequis('GERANT')
  modifier(
    @Param('id', ParseUUIDPipe) id: string,
    @Body() demande: ModifierProduitDto,
  ): Promise<ProduitVue> {
    return this.service.modifier(id, demande);
  }
}

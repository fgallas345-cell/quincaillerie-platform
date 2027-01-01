import { Controller, Get } from '@nestjs/common';
import { ApiOkResponse, ApiOperation, ApiTags } from '@nestjs/swagger';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { Categorie } from './categorie.entity.js';
import { CategorieVue, vueCategorie } from './vues.js';

/** `GET /api/v1/categories` : public, pour les filtres de la boutique. */
@ApiTags('Catégories')
@Controller('categories')
export class CategoriesController {
  constructor(
    @InjectRepository(Categorie)
    private readonly categories: Repository<Categorie>,
  ) {}

  @Get()
  @ApiOperation({ summary: 'Lister les catégories' })
  @ApiOkResponse({ type: [CategorieVue] })
  async lister(): Promise<CategorieVue[]> {
    const toutes = await this.categories.find({ order: { nom: 'ASC' } });
    return toutes.map(vueCategorie);
  }
}

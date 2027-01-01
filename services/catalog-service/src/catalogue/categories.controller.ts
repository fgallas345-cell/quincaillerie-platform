import { Controller, Get } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { Categorie } from './categorie.entity.js';
import { CategorieVue, vueCategorie } from './vues.js';

/** `GET /api/v1/categories` : public, pour les filtres de la boutique. */
@Controller('categories')
export class CategoriesController {
  constructor(
    @InjectRepository(Categorie)
    private readonly categories: Repository<Categorie>,
  ) {}

  @Get()
  async lister(): Promise<CategorieVue[]> {
    const toutes = await this.categories.find({ order: { nom: 'ASC' } });
    return toutes.map(vueCategorie);
  }
}

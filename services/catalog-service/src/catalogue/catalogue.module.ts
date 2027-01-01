import { Module } from '@nestjs/common';
import { TypeOrmModule } from '@nestjs/typeorm';
import { MessagerieModule } from '../messagerie/messagerie.module.js';
import { CategoriesController } from './categories.controller.js';
import { Categorie } from './categorie.entity.js';
import { Produit } from './produit.entity.js';
import { ProduitsController } from './produits.controller.js';
import { ProduitsService } from './produits.service.js';

/** Fonctionnalité « catalogue » : produits et catégories. */
@Module({
  imports: [TypeOrmModule.forFeature([Produit, Categorie]), MessagerieModule],
  controllers: [ProduitsController, CategoriesController],
  providers: [ProduitsService],
})
export class CatalogueModule {}

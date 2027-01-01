import { ApiProperty } from '@nestjs/swagger';
import { Categorie } from './categorie.entity.js';
import { Produit } from './produit.entity.js';

/**
 * Ce que l'API renvoie. On n'expose jamais les entités TypeORM directement : le JSON
 * resterait collé au schéma de la base, et un champ ajouté à l'entité fuiterait.
 *
 * Des classes et non des interfaces : une interface TypeScript disparaît à l'exécution,
 * et la documentation OpenAPI (@ApiProperty) a besoin de les lire.
 */
export class CategorieVue {
  @ApiProperty({ example: 'outillage' })
  code: string;

  @ApiProperty({ example: 'Outillage' })
  nom: string;
}

export class ProduitVue {
  @ApiProperty({ format: 'uuid' })
  id: string;

  @ApiProperty({ example: 'MRT-500' })
  reference: string;

  @ApiProperty({ example: 'Marteau de charpentier 500 g' })
  nom: string;

  @ApiProperty({ type: String, nullable: true })
  description: string | null;

  @ApiProperty({ description: 'Prix unitaire en FCFA', example: 4500 })
  prix: number;

  @ApiProperty({ type: CategorieVue })
  categorie: CategorieVue;

  @ApiProperty({ description: 'Faux : désactivé, plus commandable' })
  actif: boolean;

  @ApiProperty({
    description: 'À renvoyer dans PATCH : verrou optimiste',
    example: 1,
  })
  version: number;

  @ApiProperty({ format: 'date-time' })
  creeLe: string;

  @ApiProperty({ format: 'date-time' })
  modifieLe: string;
}

/** Même forme de page que dans order-service. */
export interface Page<T> {
  contenu: T[];
  page: number;
  taille: number;
  totalElements: number;
  totalPages: number;
}

/** Version documentée de Page<ProduitVue> (OpenAPI ne sait pas lire un type générique). */
export class PageProduits implements Page<ProduitVue> {
  @ApiProperty({ type: [ProduitVue] })
  contenu: ProduitVue[];

  @ApiProperty({ example: 0 })
  page: number;

  @ApiProperty({ example: 20 })
  taille: number;

  @ApiProperty({ example: 42 })
  totalElements: number;

  @ApiProperty({ example: 3 })
  totalPages: number;
}

export function vueCategorie(categorie: Categorie): CategorieVue {
  return { code: categorie.code, nom: categorie.nom };
}

export function vueProduit(produit: Produit): ProduitVue {
  return {
    id: produit.id,
    reference: produit.reference,
    nom: produit.nom,
    description: produit.description,
    prix: produit.prix,
    categorie: vueCategorie(produit.categorie),
    actif: produit.actif,
    version: produit.version,
    creeLe: produit.creeLe.toISOString(),
    modifieLe: produit.modifieLe.toISOString(),
  };
}

import { Categorie } from './categorie.entity.js';
import { Produit } from './produit.entity.js';

/**
 * Ce que l'API renvoie. On n'expose jamais les entités TypeORM directement : le JSON
 * resterait collé au schéma de la base, et un champ ajouté à l'entité fuiterait.
 */
export interface CategorieVue {
  code: string;
  nom: string;
}

export interface ProduitVue {
  id: string;
  reference: string;
  nom: string;
  description: string | null;
  /** Prix unitaire en FCFA. */
  prix: number;
  categorie: CategorieVue;
  actif: boolean;
  /** À renvoyer dans `PATCH` : c'est le verrou optimiste. */
  version: number;
  creeLe: string;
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

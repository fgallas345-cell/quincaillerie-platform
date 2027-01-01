import { HttpException, HttpStatus } from '@nestjs/common';

/**
 * Types d'erreur (champ `type` de la RFC 9457). Même adresse de base qu'order-service :
 * un client programme sa réaction sur le `type`, jamais sur le texte.
 */
const BASE = 'https://api.quincaillerie.example/problemes/';

export const TypesProbleme = {
  DONNEES_INVALIDES: `${BASE}donnees-invalides`,
  NON_AUTHENTIFIE: `${BASE}non-authentifie`,
  ACCES_REFUSE: `${BASE}acces-refuse`,
  PRODUIT_INTROUVABLE: `${BASE}produit-introuvable`,
  CATEGORIE_INCONNUE: `${BASE}categorie-inconnue`,
  REFERENCE_DEJA_UTILISEE: `${BASE}reference-deja-utilisee`,
  VERSION_PERIMEE: `${BASE}version-perimee`,
  ERREUR_INTERNE: `${BASE}erreur-interne`,
} as const;

/** Un champ refusé par la validation : ce que l'interface affiche à côté du champ. */
export interface ErreurChamp {
  champ: string;
  message: string;
}

/**
 * Une erreur métier, transformée en réponse Problem Details par FiltreProblemes.
 * `extensions` : champs en plus autorisés par la RFC 9457 (par exemple `versionActuelle`).
 */
export class ErreurMetier extends HttpException {
  constructor(
    statut: HttpStatus,
    readonly type: string,
    readonly titre: string,
    readonly detail: string,
    readonly extensions: Record<string, unknown> = {},
  ) {
    super(detail, statut);
  }

  static donneesInvalides(detail: string, erreurs: ErreurChamp[] = []) {
    return new ErreurMetier(
      HttpStatus.BAD_REQUEST,
      TypesProbleme.DONNEES_INVALIDES,
      'Données invalides',
      detail,
      { erreurs },
    );
  }

  static nonAuthentifie(detail: string) {
    return new ErreurMetier(
      HttpStatus.UNAUTHORIZED,
      TypesProbleme.NON_AUTHENTIFIE,
      'Non authentifié',
      detail,
    );
  }

  static accesRefuse(detail: string) {
    return new ErreurMetier(
      HttpStatus.FORBIDDEN,
      TypesProbleme.ACCES_REFUSE,
      'Accès refusé',
      detail,
    );
  }

  static produitIntrouvable(id: string) {
    return new ErreurMetier(
      HttpStatus.NOT_FOUND,
      TypesProbleme.PRODUIT_INTROUVABLE,
      'Produit introuvable',
      `Aucun produit ${id}.`,
    );
  }

  /** 400 et non 404 : la ressource demandée est le produit ; la catégorie est une donnée. */
  static categorieInconnue(code: string) {
    return new ErreurMetier(
      HttpStatus.BAD_REQUEST,
      TypesProbleme.CATEGORIE_INCONNUE,
      'Catégorie inconnue',
      `Catégorie inconnue : ${code}.`,
      { categorie: code },
    );
  }

  static referenceDejaUtilisee(reference: string) {
    return new ErreurMetier(
      HttpStatus.CONFLICT,
      TypesProbleme.REFERENCE_DEJA_UTILISEE,
      'Référence déjà utilisée',
      `La référence ${reference} existe déjà.`,
      { reference },
    );
  }

  static versionPerimee(versionActuelle: number, versionRecue: number) {
    return new ErreurMetier(
      HttpStatus.CONFLICT,
      TypesProbleme.VERSION_PERIMEE,
      'Version périmée',
      `Le produit a été modifié entre-temps (version ${versionActuelle}, reçue ${versionRecue}). Relire le produit puis recommencer.`,
      { versionActuelle },
    );
  }
}

import { HttpException, HttpStatus } from '@nestjs/common';

/**
 * Types d'erreur (champ `type` de la RFC 9457). Même adresse de base que les autres
 * services : un client programme sa réaction sur le `type`, jamais sur le texte.
 */
const BASE = 'https://api.quincaillerie.example/problemes/';

export const TypesProbleme = {
  DONNEES_INVALIDES: `${BASE}donnees-invalides`,
  NON_AUTHENTIFIE: `${BASE}non-authentifie`,
  ACCES_REFUSE: `${BASE}acces-refuse`,
  ERREUR_INTERNE: `${BASE}erreur-interne`,
} as const;

/** Un champ refusé par la validation : ce que l'interface affiche à côté du champ. */
export interface ErreurChamp {
  champ: string;
  message: string;
}

/** Une erreur métier, transformée en réponse Problem Details par FiltreProblemes. */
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
}

import {
  CanActivate,
  ExecutionContext,
  Injectable,
  SetMetadata,
  UseGuards,
  applyDecorators,
} from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import type { Request } from 'express';
import { ErreurMetier } from '../erreurs/erreur-metier.js';

/** Les trois rôles du cahier des charges, tels qu'ils seront définis dans Keycloak. */
export type Role = 'CLIENT' | 'GERANT' | 'LIVREUR';
const ROLES: readonly Role[] = ['CLIENT', 'GERANT', 'LIVREUR'];

export const EN_TETE_ROLE = 'x-role';
const CLE_ROLE_REQUIS = 'roleRequis';

/**
 * Réserve une route à un rôle : `@RoleRequis('GERANT')`.
 *
 * PROVISOIRE (lots 2 à 4) : le rôle est lu dans l'en-tête `X-Role`. Ce n'est PAS de la
 * sécurité, n'importe qui peut l'écrire ; ça permet de coder et de tester le contrôle
 * d'accès dès maintenant. Au lot 5, le garde lira le rôle dans le JWT vérifié, et les
 * routes n'auront pas à changer.
 */
export function RoleRequis(role: Role) {
  return applyDecorators(
    SetMetadata(CLE_ROLE_REQUIS, role),
    UseGuards(GardeRole),
  );
}

/**
 * Un « guard » Nest décide, avant le contrôleur, si la requête peut passer.
 * 401 : on ne sait pas qui appelle. 403 : on sait, mais ce n'est pas le bon rôle.
 */
@Injectable()
export class GardeRole implements CanActivate {
  constructor(private readonly reflecteur: Reflector) {}

  canActivate(contexte: ExecutionContext): boolean {
    const requis = this.reflecteur.get<Role | undefined>(
      CLE_ROLE_REQUIS,
      contexte.getHandler(),
    );
    if (requis === undefined) {
      return true;
    }
    const requete = contexte.switchToHttp().getRequest<Request>();
    const recu = requete.header(EN_TETE_ROLE);
    if (recu === undefined || !ROLES.includes(recu as Role)) {
      throw ErreurMetier.nonAuthentifie(
        "L'en-tête X-Role est obligatoire (CLIENT, GERANT ou LIVREUR).",
      );
    }
    if (recu !== requis) {
      throw ErreurMetier.accesRefuse(`Réservé au rôle ${requis}.`);
    }
    return true;
  }
}

/** Vrai si la requête déclare le rôle donné (pour les routes publiques à double usage). */
export function aLeRole(requete: Request, role: Role): boolean {
  return requete.header(EN_TETE_ROLE) === role;
}

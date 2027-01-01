import { isUtf8 } from 'node:buffer';
import {
  CallHandler,
  ExecutionContext,
  Injectable,
  NestInterceptor,
} from '@nestjs/common';
import type { Request } from 'express';
import { Observable } from 'rxjs';
import { ErreurMetier } from '../erreurs/erreur-metier.js';

/**
 * Refuse un corps de requête qui n'est pas de l'UTF-8 valide.
 *
 * Sans ce contrôle, Express remplace en silence chaque octet invalide par « � » : un
 * client mal réglé (curl sous Windows, PowerShell 5.1 sans charset=utf-8) enregistrerait
 * « Niveau � bulle » au lieu de « Niveau à bulle », sans que personne ne le voie. Une
 * donnée refusée avec un message clair vaut mieux qu'une donnée corrompue en silence.
 *
 * Le contrôle porte sur les octets reçus (`rawBody`, conservé grâce à l'option
 * `rawBody: true` à la création de l'application), pas sur le texte déjà décodé.
 * Un intercepteur s'exécute avant la validation et ses erreurs passent par le filtre
 * Problem Details, comme toutes les autres.
 */
@Injectable()
export class IntercepteurUtf8 implements NestInterceptor {
  intercept(
    contexte: ExecutionContext,
    suite: CallHandler,
  ): Observable<unknown> {
    const requete = contexte
      .switchToHttp()
      .getRequest<Request & { rawBody?: Buffer }>();
    if (requete.rawBody !== undefined && !isUtf8(requete.rawBody)) {
      throw ErreurMetier.donneesInvalides(
        'Le corps de la requête doit être encodé en UTF-8 (ajouter « charset=utf-8 » au Content-Type si besoin).',
      );
    }
    return suite.handle();
  }
}

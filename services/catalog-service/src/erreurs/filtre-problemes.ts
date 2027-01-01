import {
  ArgumentsHost,
  Catch,
  ExceptionFilter,
  HttpException,
  HttpStatus,
  Logger,
} from '@nestjs/common';
import type { Request, Response } from 'express';
import { STATUS_CODES } from 'node:http';
import { ErreurMetier, TypesProbleme } from './erreur-metier.js';

/** Corps d'une réponse d'erreur (RFC 9457), identique à celui d'order-service. */
export interface Probleme {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  correlationId?: string;
  [extension: string]: unknown;
}

/**
 * Point unique qui transforme TOUTE erreur en réponse Problem Details
 * (`Content-Type: application/problem+json`) :
 * - nos erreurs métier : leur type, titre et détail ;
 * - les erreurs standard de Nest (route inconnue, identifiant mal formé...) : le type
 *   générique « about:blank » de la RFC, sauf 400 qui devient « données invalides » ;
 * - une erreur imprévue : 500 sans aucun détail technique, trace complète dans les logs.
 */
@Catch()
export class FiltreProblemes implements ExceptionFilter {
  private readonly journal = new Logger(FiltreProblemes.name);

  catch(erreur: unknown, hote: ArgumentsHost): void {
    const contexte = hote.switchToHttp();
    const requete = contexte.getRequest<Request & { id?: string }>();
    const reponse = contexte.getResponse<Response>();

    // Les sondes de santé gardent le corps de Terminus (503 avec « db: down » et la
    // cause) : c'est le diagnostic qu'on vient y chercher.
    if (
      erreur instanceof HttpException &&
      requete.originalUrl.startsWith('/actuator/')
    ) {
      reponse.status(erreur.getStatus()).json(erreur.getResponse());
      return;
    }

    const probleme = this.versProbleme(erreur);
    probleme.instance = requete.originalUrl.split('?')[0];
    // pino-http range le correlationId de la requête dans requete.id.
    if (requete.id !== undefined) {
      probleme.correlationId = String(requete.id);
    }

    reponse
      .status(probleme.status)
      .type('application/problem+json')
      .send(JSON.stringify(probleme));
  }

  private versProbleme(erreur: unknown): Probleme {
    if (erreur instanceof ErreurMetier) {
      return {
        type: erreur.type,
        title: erreur.titre,
        status: erreur.getStatus(),
        detail: erreur.detail,
        instance: '',
        ...erreur.extensions,
      };
    }
    if (erreur instanceof HttpException) {
      const statut = erreur.getStatus();
      return {
        type:
          statut === HttpStatus.BAD_REQUEST
            ? TypesProbleme.DONNEES_INVALIDES
            : 'about:blank',
        title: STATUS_CODES[statut] ?? 'Erreur',
        status: statut,
        detail: messageDe(erreur),
        instance: '',
      };
    }
    this.journal.error(erreur, 'Erreur inattendue');
    return {
      type: TypesProbleme.ERREUR_INTERNE,
      title: 'Erreur interne',
      status: HttpStatus.INTERNAL_SERVER_ERROR,
      detail:
        "Une erreur inattendue s'est produite. Communiquez le correlationId au support.",
      instance: '',
    };
  }
}

/** Le message d'une HttpException de Nest, qui peut être un texte ou un objet. */
function messageDe(erreur: HttpException): string {
  const corps = erreur.getResponse();
  if (typeof corps === 'string') {
    return corps;
  }
  const message = (corps as { message?: unknown }).message;
  if (Array.isArray(message)) {
    return message.join(' ; ');
  }
  return typeof message === 'string' ? message : erreur.message;
}

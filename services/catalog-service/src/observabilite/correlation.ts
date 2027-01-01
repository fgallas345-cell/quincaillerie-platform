import { randomUUID } from 'node:crypto';

/** Même en-tête et mêmes règles qu'order-service (FiltreCorrelationId). */
export const EN_TETE_CORRELATION = 'X-Correlation-Id';

// On n'accepte pas n'importe quoi venant de l'extérieur : une valeur libre pourrait
// injecter de fausses lignes dans les logs ou les faire exploser en taille.
const FORMAT_VALIDE = /^[A-Za-z0-9-]{8,64}$/;

/**
 * Garde l'identifiant reçu s'il est bien formé (c'est ce qui permet de suivre une
 * commande d'un service à l'autre), sinon en crée un nouveau.
 */
export function choisirCorrelationId(
  recu: string | string[] | undefined,
): string {
  return typeof recu === 'string' && FORMAT_VALIDE.test(recu)
    ? recu
    : randomUUID();
}

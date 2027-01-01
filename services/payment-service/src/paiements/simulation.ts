/**
 * Le résultat de l'opérateur Mobile Money simulé. Aucune connexion à Wave ou Orange Money
 * (hors périmètre V1, cahier des charges).
 */
export type ResultatOperateur =
  | { issue: 'REUSSI' }
  | { issue: 'ECHOUE'; motif: string }
  | { issue: 'SANS_REPONSE' };

export const MOTIF_REFUS =
  "Transaction refusée par l'opérateur Mobile Money (simulation)";

/**
 * Cahier des charges : le numéro de téléphone décide du résultat. S'il finit par 00, le
 * paiement est refusé ; par 99, il reste sans réponse ; sinon, il réussit.
 */
export function simulerOperateur(telephone: string): ResultatOperateur {
  if (telephone.endsWith('00')) {
    return { issue: 'ECHOUE', motif: MOTIF_REFUS };
  }
  if (telephone.endsWith('99')) {
    return { issue: 'SANS_REPONSE' };
  }
  return { issue: 'REUSSI' };
}

/**
 * Le numéro tel qu'on a le droit de le garder et de l'afficher : seuls les deux derniers
 * chiffres (« 770000001 » → « *******01 »). Une donnée personnelle complète n'est ni stockée
 * ni journalisée.
 */
export function masquerTelephone(telephone: string): string {
  return '*'.repeat(Math.max(telephone.length - 2, 0)) + telephone.slice(-2);
}

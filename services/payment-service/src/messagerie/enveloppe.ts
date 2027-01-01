/**
 * L'enveloppe commune à tous les événements : exactement les champs du contrat
 * contracts/evenements/enveloppe.schema.json. Les tests vérifient chaque message publié contre
 * ce contrat.
 */
export interface Enveloppe<D = unknown> {
  eventId: string;
  type: string;
  version: number;
  occurredAt: string;
  correlationId: string;
  data: D;
}

/** L'exchange unique des événements (cahier des charges). */
export const EXCHANGE = 'commerce.events';

/**
 * Un message qui ne pourra JAMAIS être traité (illisible, type inconnu, champ absent) : il
 * part directement dans la file morte, sans nouvel essai inutile.
 */
export class EvenementInvalide extends Error {
  override readonly name = 'EvenementInvalide';
}

// UUID au format RFC 9562 (version 1 à 8, variante RFC), comme @IdentifiantConforme
// dans order-service.
const UUID =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export function estUuid(valeur: unknown): valeur is string {
  return typeof valeur === 'string' && UUID.test(valeur);
}

/** Lit et contrôle l'enveloppe d'un message reçu ; EvenementInvalide sinon. */
export function lireEnveloppe(
  corps: Buffer,
): Enveloppe<Record<string, unknown>> {
  let brut: unknown;
  try {
    brut = JSON.parse(corps.toString('utf8'));
  } catch {
    throw new EvenementInvalide('Message illisible (pas du JSON)');
  }
  const e = brut as Partial<Enveloppe<unknown>> | null;
  if (
    e === null ||
    typeof e !== 'object' ||
    !estUuid(e.eventId) ||
    typeof e.type !== 'string' ||
    typeof e.correlationId !== 'string' ||
    e.correlationId.length === 0 ||
    typeof e.data !== 'object' ||
    e.data === null
  ) {
    throw new EvenementInvalide('Enveloppe incomplète ou mal formée');
  }
  return e as Enveloppe<Record<string, unknown>>;
}

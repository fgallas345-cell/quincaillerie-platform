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

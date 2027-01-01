import { readdirSync, readFileSync } from 'node:fs';
import { Ajv2020 } from 'ajv/dist/2020.js';
import ajoutFormats from 'ajv-formats';

/**
 * Les contrats de contracts/evenements/, lus sur le disque et compilés avec Ajv (JSON Schema
 * 2020-12), exactement comme contracts/verifier.test.mjs. Chaque message publié par le service
 * est vérifié contre son contrat.
 */
const dossier = new URL('../../../../contracts/evenements/', import.meta.url);
const lire = (nom: string): Record<string, unknown> =>
  JSON.parse(readFileSync(new URL(nom, dossier), 'utf8')) as Record<
    string,
    unknown
  >;

const ajv = new Ajv2020({ strict: true, allErrors: true });
ajv.addKeyword('x-producteur');
ajv.addKeyword('x-consommateurs');
ajoutFormats.default(ajv);
ajv.addSchema(lire('enveloppe.schema.json'), 'enveloppe.schema.json');

const validateurs = new Map(
  readdirSync(dossier)
    .filter((nom) => nom.endsWith('.v1.schema.json'))
    .map((nom) => [nom.replace('.v1.schema.json', ''), ajv.compile(lire(nom))]),
);

/** Les violations du contrat de ce type (liste vide : message conforme). */
export function violations(type: string, message: unknown): string[] {
  const valider = validateurs.get(type);
  if (valider === undefined) {
    return [`aucun contrat pour ${type}`];
  }
  return valider(message)
    ? []
    : (valider.errors ?? []).map((e) => `${e.instancePath} ${e.message ?? ''}`);
}

// Vérification des contrats d'événements : `npm test` dans contracts/.
//
// Lancé en CI : un schéma cassé, un exemple faux, ou une topologie RabbitMQ qui ne suit plus
// les contrats fait échouer la vérification avant que le problème n'atteigne un service.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import Ajv2020 from 'ajv/dist/2020.js';
import ajoutFormats from 'ajv-formats';

const ici = path.dirname(fileURLToPath(import.meta.url));
const dossier = path.join(ici, 'evenements');
const lire = (fichier) => JSON.parse(fs.readFileSync(fichier, 'utf8'));

const enveloppe = lire(path.join(dossier, 'enveloppe.schema.json'));
const types = enveloppe.properties.type.enum;
const schemas = Object.fromEntries(
  types.map((type) => [type, lire(path.join(dossier, `${type}.v1.schema.json`))]),
);
const exemples = Object.fromEntries(
  types.map((type) => [type, lire(path.join(dossier, 'exemples', `${type}.v1.json`))]),
);

// strict : un mot-clé inconnu dans un schéma (faute de frappe) est une erreur.
// allowMatchingProperties / x- : nos annotations x-producteur et x-consommateurs sont permises.
const ajv = new Ajv2020({ strict: true, allErrors: true });
ajv.addKeyword('x-producteur');
ajv.addKeyword('x-consommateurs');
ajoutFormats.default(ajv);
ajv.addSchema(enveloppe, 'enveloppe.schema.json');
const valideurs = Object.fromEntries(
  types.map((type) => [type, ajv.compile(schemas[type])]),
);

const copie = (objet) => structuredClone(objet);

test('chaque type de l’enveloppe a un schéma et un exemple, et aucun fichier n’est orphelin', () => {
  const fichiers = fs
    .readdirSync(dossier)
    .filter((f) => f.endsWith('.v1.schema.json'))
    .map((f) => f.replace('.v1.schema.json', ''))
    .sort();
  assert.deepEqual(fichiers, [...types].sort());
  assert.equal(types.length, 10);
});

for (const type of types) {
  test(`${type} : l’exemple respecte le schéma`, () => {
    const valide = valideurs[type](exemples[type]);
    assert.ok(valide, JSON.stringify(valideurs[type].errors, null, 2));
  });

  test(`${type} : les exemples faussés sont refusés`, () => {
    const faux = {
      'sans eventId': (e) => delete e.eventId,
      'eventId non UUID': (e) => (e.eventId = 'pas-un-uuid'),
      'date sans fuseau UTC': (e) => (e.occurredAt = '2027-01-15T10:32:00'),
      'correlationId avec un retour à la ligne': (e) => (e.correlationId = 'abcdefgh\nfaux'),
      'mauvais type': (e) => (e.type = type === 'commande.creee' ? 'stock.reserve' : 'commande.creee'),
      'version 2': (e) => (e.version = 2),
      'sans data': (e) => delete e.data,
      [`sans ${schemas[type].properties.data.required[0]}`]: (e) =>
        delete e.data[schemas[type].properties.data.required[0]],
    };
    for (const [cas, fausser] of Object.entries(faux)) {
      const message = copie(exemples[type]);
      fausser(message);
      assert.equal(valideurs[type](message), false, `accepté à tort : ${cas}`);
    }
  });

  test(`${type} : un champ en plus est accepté (ajouter un champ ne casse pas les consommateurs)`, () => {
    const message = copie(exemples[type]);
    message.data.champAjouteDansUneFutureVersion = 'ignoré';
    message.champDEnveloppeFutur = 'ignoré';
    assert.ok(valideurs[type](message));
  });
}

test('la topologie RabbitMQ suit exactement les contrats (producteur → consommateurs)', () => {
  const definitions = lire(path.join(ici, '..', 'infra', 'rabbitmq', 'definitions.json'));
  const attendues = types
    .flatMap((type) =>
      schemas[type]['x-consommateurs'].map((service) => `${type} → ${service}.evenements`),
    )
    .sort();
  const reelles = definitions.bindings
    .filter((liaison) => liaison.source === 'commerce.events')
    .map((liaison) => `${liaison.routing_key} → ${liaison.destination}`)
    .sort();
  assert.deepEqual(reelles, attendues);
});

test('chaque service a sa file d’attente, qui lui renvoie les messages après le délai', () => {
  const definitions = lire(path.join(ici, '..', 'infra', 'rabbitmq', 'definitions.json'));
  const files = new Map(definitions.queues.map((file) => [file.name, file.arguments]));
  const services = [...new Set(types.flatMap((type) => schemas[type]['x-consommateurs']))];
  for (const service of services) {
    const attente = files.get(`${service}.evenements.attente`);
    assert.ok(attente, `file d’attente absente pour ${service}`);
    assert.equal(attente['x-queue-type'], 'quorum');
    assert.ok(attente['x-message-ttl'] > 0, `délai absent pour ${service}`);
    // Exchange par défaut ('') : la clé de routage est le nom de la file d’origine.
    assert.equal(attente['x-dead-letter-exchange'], '');
    assert.equal(attente['x-dead-letter-routing-key'], `${service}.evenements`);
    assert.ok(files.has(`${service}.evenements`));
  }
});

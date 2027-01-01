import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { DataSource, QueryFailedError } from 'typeorm';
import {
  Paiement,
  type StatutPaiement,
} from '../src/paiements/paiement.entity.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/** Le schéma créé par la migration, vérifié sur un vrai PostgreSQL. */
describe('Schéma de la base (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    base = app.get(DataSource);
  });

  afterAll(async () => {
    await app.close();
  });

  const paiement = (commandeId: string, statut: StatutPaiement): Paiement => ({
    id: randomUUID(),
    commandeId,
    montant: 4_500,
    telephoneMasque: '*******01',
    statut,
    motif: null,
    creeLe: new Date(),
    modifieLe: new Date(),
  });

  it('les migrations sont appliquées', async () => {
    const lignes: { name: string }[] = await base.query(
      'SELECT name FROM historique_migrations',
    );
    expect(lignes.map((l) => l.name)).toEqual(['CreerPaiements1798790400000']);
  });

  it('les entités correspondent exactement au schéma (équivalent de ddl-auto: validate)', async () => {
    const difference = await base.driver.createSchemaBuilder().log();
    expect(difference.upQueries.map((q) => q.query)).toEqual([]);
  });

  it('un seul paiement réussi par commande, garanti par la base', async () => {
    const commandeId = randomUUID();
    await base.getRepository(Paiement).insert(paiement(commandeId, 'ECHOUE'));
    await base.getRepository(Paiement).insert(paiement(commandeId, 'REUSSI'));

    await expect(
      base.getRepository(Paiement).insert(paiement(commandeId, 'REUSSI')),
    ).rejects.toThrow(QueryFailedError);
  });

  it('un statut inconnu est refusé par la base', async () => {
    await expect(
      base
        .getRepository(Paiement)
        .insert(paiement(randomUUID(), 'PAYE' as StatutPaiement)),
    ).rejects.toThrow(/ck_paiement_statut/);
  });

  it('un montant BIGINT revient comme un nombre', async () => {
    const ligne = paiement(randomUUID(), 'REUSSI');
    await base.getRepository(Paiement).insert(ligne);

    const relu = await base
      .getRepository(Paiement)
      .findOneByOrFail({ id: ligne.id });

    expect(relu.montant).toBe(4_500);
  });
});

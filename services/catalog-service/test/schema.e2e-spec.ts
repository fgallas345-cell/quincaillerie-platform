import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { DataSource, QueryFailedError } from 'typeorm';
import { Categorie } from '../src/catalogue/categorie.entity.js';
import { Produit } from '../src/catalogue/produit.entity.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/**
 * Le schéma créé par la migration, vérifié sur un vrai PostgreSQL.
 * Chaque test crée ses propres données, avec des identifiants uniques : les tests ne se
 * gênent pas, même en parallèle, et sans vider la base.
 */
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

  it('les migrations sont appliquées dans l’ordre', async () => {
    const lignes: { name: string }[] = await base.query(
      'SELECT name FROM historique_migrations',
    );
    expect(lignes.map((l) => l.name)).toEqual([
      'CreerCatalogue1798761600000',
      'AjouterCategories1798765200000',
      'TrierLesNomsEnFrancais1798768800000',
      'CreerOutbox1798772400000',
    ]);
  });

  it('les entités correspondent exactement au schéma (équivalent de ddl-auto: validate)', async () => {
    // TypeORM calcule les requêtes qu'il faudrait pour aligner la base sur les entités.
    // Aucune requête = entités et migration décrivent le même schéma.
    const difference = await base.driver.createSchemaBuilder().log();
    expect(difference.upQueries.map((q) => q.query)).toEqual([]);
  });

  it('un prix BIGINT revient comme un nombre, pas comme du texte', async () => {
    const categorie = await creerCategorie();
    const id = await creerProduit(categorie.id, { prix: 4_500 });

    const relu = await base.getRepository(Produit).findOneByOrFail({ id });

    expect(relu.prix).toBe(4_500);
    expect(typeof relu.prix).toBe('number');
    expect(relu.version).toBe(1);
    expect(relu.actif).toBe(true);
  });

  it('la référence produit est unique', async () => {
    const categorie = await creerCategorie();
    const reference = referenceUnique();
    await creerProduit(categorie.id, { reference });

    await expect(creerProduit(categorie.id, { reference })).rejects.toThrow(
      /uk_produit_reference/,
    );
  });

  it.each([
    [
      'une référence en minuscules',
      { reference: 'mrt-500' },
      /ck_produit_reference_format/,
    ],
    ['un prix négatif', { prix: -1 }, /ck_produit_prix_positif/],
    ['un nom vide', { nom: '   ' }, /ck_produit_nom_non_vide/],
  ])('refuse %s', async (_cas, valeurs, contrainte) => {
    const categorie = await creerCategorie();
    await expect(creerProduit(categorie.id, valeurs)).rejects.toThrow(
      contrainte,
    );
  });

  it('refuse un produit dont la catégorie n’existe pas', async () => {
    await expect(creerProduit(randomUUID())).rejects.toBeInstanceOf(
      QueryFailedError,
    );
  });

  it('refuse un code de catégorie qui ne convient pas à une URL', async () => {
    await expect(creerCategorie('Outils Électriques')).rejects.toThrow(
      /ck_categorie_code_format/,
    );
  });

  // ---------- Outils ----------

  function referenceUnique(): string {
    return 'REF-' + randomUUID().slice(0, 8).toUpperCase();
  }

  async function creerCategorie(code?: string): Promise<Categorie> {
    const suffixe = randomUUID().slice(0, 8);
    return base.getRepository(Categorie).save({
      id: randomUUID(),
      code: code ?? `cat-${suffixe}`,
      nom: `Catégorie ${suffixe}`,
    });
  }

  async function creerProduit(
    categorieId: string,
    valeurs: Partial<Pick<Produit, 'reference' | 'nom' | 'prix'>> = {},
  ): Promise<string> {
    const id = randomUUID();
    await base.getRepository(Produit).insert({
      id,
      reference: valeurs.reference ?? referenceUnique(),
      nom: valeurs.nom ?? 'Marteau de charpentier 500 g',
      prix: valeurs.prix ?? 4_500,
      categorieId,
    });
    return id;
  }
});

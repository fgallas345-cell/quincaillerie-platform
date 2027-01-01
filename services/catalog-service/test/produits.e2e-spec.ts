import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/**
 * API du catalogue, de la requête HTTP jusqu'au vrai PostgreSQL.
 *
 * Isolation : chaque test tire un mot unique (`marqueur`) et le met dans le nom de ses
 * produits. Une recherche sur ce mot ne trouve que ses produits, même si d'autres tests
 * écrivent dans la même base au même moment.
 */
describe('API du catalogue (e2e)', () => {
  let app: INestApplication<App>;
  let marqueur: string;

  const GERANT = { 'X-Role': 'GERANT' };

  beforeAll(async () => {
    app = await creerApplicationDeTest();
  });

  afterAll(async () => {
    await app.close();
  });

  beforeEach(() => {
    marqueur = 'zq' + randomUUID().replaceAll('-', '').slice(0, 10);
  });

  const http = () => request(app.getHttpServer());

  /** Crée un produit par l'API, comme le ferait le gérant. */
  async function creerProduit(valeurs: Record<string, unknown> = {}) {
    const reponse = await http()
      .post('/api/v1/produits')
      .set(GERANT)
      .send({
        reference: 'REF-' + randomUUID().slice(0, 8).toUpperCase(),
        nom: `Marteau ${marqueur}`,
        prix: 4_500,
        categorie: 'outillage',
        ...valeurs,
      })
      .expect(201);
    return reponse.body;
  }

  // ---------- Catégories ----------

  describe('GET /categories', () => {
    it('liste les 7 catégories de référence, triées par nom', async () => {
      const reponse = await http().get('/api/v1/categories').expect(200);

      expect(reponse.body).toHaveLength(7);
      expect(reponse.body).toContainEqual({
        code: 'outillage',
        nom: 'Outillage',
      });
      const noms = reponse.body.map((c: { nom: string }) => c.nom);
      expect(noms).toEqual([...noms].sort((a, b) => a.localeCompare(b, 'fr')));
    });
  });

  // ---------- Création (EF-02) ----------

  describe('POST /produits', () => {
    it('crée un produit : 201, adresse, version 1, actif', async () => {
      const reponse = await http()
        .post('/api/v1/produits')
        .set(GERANT)
        .send({
          reference: 'MRT-' + randomUUID().slice(0, 6).toUpperCase(),
          nom: `  Marteau de charpentier ${marqueur}  `,
          prix: 4_500,
          categorie: 'outillage',
        })
        .expect(201);

      expect(reponse.headers.location).toBe(
        `/api/v1/produits/${reponse.body.id}`,
      );
      expect(reponse.body).toMatchObject({
        nom: `Marteau de charpentier ${marqueur}`,
        prix: 4_500,
        description: null,
        categorie: { code: 'outillage', nom: 'Outillage' },
        actif: true,
        version: 1,
      });
    });

    it('sans rôle : 401 ; avec un autre rôle que GERANT : 403', async () => {
      const corps = {
        reference: 'REF-401',
        nom: 'X',
        prix: 1,
        categorie: 'outillage',
      };
      await http().post('/api/v1/produits').send(corps).expect(401);
      await http()
        .post('/api/v1/produits')
        .set('X-Role', 'CLIENT')
        .send(corps)
        .expect(403);
    });

    it('une référence déjà utilisée : 409', async () => {
      const produit = await creerProduit();

      await http()
        .post('/api/v1/produits')
        .set(GERANT)
        .send({
          reference: produit.reference,
          nom: 'Autre',
          prix: 1,
          categorie: 'outillage',
        })
        .expect(409);
    });

    it('une catégorie inconnue : 400', async () => {
      const reponse = await http()
        .post('/api/v1/produits')
        .set(GERANT)
        .send({
          reference: 'REF-CAT',
          nom: 'X',
          prix: 1,
          categorie: 'inexistante',
        })
        .expect(400);
      expect(reponse.body.message).toContain('inexistante');
    });

    it.each([
      ['une référence en minuscules', { reference: 'mrt-500' }],
      ['un prix négatif', { prix: -1 }],
      ['un prix à virgule', { prix: 12.5 }],
      ['un prix en texte', { prix: '4500' }],
      ['un nom vide', { nom: '   ' }],
      ['un champ inconnu', { prixx: 5000 }],
    ])('refuse %s : 400', async (_cas, valeurs) => {
      await http()
        .post('/api/v1/produits')
        .set(GERANT)
        .send({
          reference: 'REF-VALIDE',
          nom: 'Marteau',
          prix: 4_500,
          categorie: 'outillage',
          ...valeurs,
        })
        .expect(400);
    });
  });

  // ---------- Lecture ----------

  describe('GET /produits/:id', () => {
    it('lit un produit', async () => {
      const produit = await creerProduit();

      const reponse = await http()
        .get(`/api/v1/produits/${produit.id}`)
        .expect(200);

      expect(reponse.body).toEqual(produit);
    });

    it('un identifiant mal formé : 400 ; inconnu : 404', async () => {
      await http().get('/api/v1/produits/pas-un-uuid').expect(400);
      await http().get(`/api/v1/produits/${randomUUID()}`).expect(404);
    });
  });

  // ---------- Recherche (EF-01) ----------

  describe('GET /produits (recherche)', () => {
    it('cherche un mot au milieu du nom, sans tenir compte des majuscules', async () => {
      await creerProduit({ nom: `Grand MARTEAU ${marqueur} de coffreur` });

      const reponse = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur.toUpperCase() })
        .expect(200);

      expect(reponse.body.totalElements).toBe(1);
      expect(reponse.body.contenu[0].nom).toContain('MARTEAU');
    });

    it('pagine par 20 par défaut, triés par nom', async () => {
      for (let i = 0; i < 25; i++) {
        await creerProduit({
          nom: `${marqueur} article ${String(i).padStart(2, '0')}`,
        });
      }

      const page0 = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur })
        .expect(200);
      const page1 = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur, page: 1 })
        .expect(200);

      expect(page0.body).toMatchObject({
        page: 0,
        taille: 20,
        totalElements: 25,
        totalPages: 2,
      });
      expect(page0.body.contenu).toHaveLength(20);
      expect(page0.body.contenu[0].nom).toBe(`${marqueur} article 00`);
      expect(page1.body.contenu).toHaveLength(5);
      expect(page1.body.contenu[4].nom).toBe(`${marqueur} article 24`);
    });

    it('filtre par catégorie', async () => {
      await creerProduit({
        nom: `Robinet ${marqueur}`,
        categorie: 'plomberie',
      });
      await creerProduit({ nom: `Marteau ${marqueur}` });

      const reponse = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur, categorie: 'plomberie' })
        .expect(200);

      expect(reponse.body.contenu.map((p: { nom: string }) => p.nom)).toEqual([
        `Robinet ${marqueur}`,
      ]);
    });

    it('les caractères % et _ sont cherchés tels quels', async () => {
      await creerProduit({ nom: `${marqueur} remise 50%` });

      const exact = await http()
        .get('/api/v1/produits')
        .query({ recherche: `${marqueur} remise 50%` });
      const joker = await http()
        .get('/api/v1/produits')
        .query({ recherche: `${marqueur} remise 5_%` });

      expect(exact.body.totalElements).toBe(1);
      expect(joker.body.totalElements).toBe(0);
    });

    it('cache les produits désactivés, sauf au gérant qui le demande', async () => {
      const produit = await creerProduit();
      await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send({ version: 1, actif: false })
        .expect(200);

      const publique = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur });
      const gerant = await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur, inclureInactifs: true })
        .set(GERANT);

      expect(publique.body.totalElements).toBe(0);
      expect(gerant.body.totalElements).toBe(1);
      await http()
        .get('/api/v1/produits')
        .query({ recherche: marqueur, inclureInactifs: true })
        .expect(403);
    });

    it('?ids= renvoie les produits demandés, désactivés compris (besoin d’order-service)', async () => {
      const actif = await creerProduit({ nom: `Actif ${marqueur}` });
      const desactive = await creerProduit({ nom: `Retiré ${marqueur}` });
      await http()
        .patch(`/api/v1/produits/${desactive.id}`)
        .set(GERANT)
        .send({ version: 1, actif: false })
        .expect(200);

      const reponse = await http()
        .get('/api/v1/produits')
        .query({ ids: [actif.id, desactive.id, randomUUID()].join(',') })
        .expect(200);

      expect(
        reponse.body.contenu.map((p: { id: string; actif: boolean }) => [
          p.id,
          p.actif,
        ]),
      ).toEqual(
        expect.arrayContaining([
          [actif.id, true],
          [desactive.id, false],
        ]),
      );
      expect(reponse.body.totalElements).toBe(2);
    });

    it.each([
      ['un identifiant mal formé dans ids', { ids: 'pas-un-uuid' }],
      [
        'plus de 50 identifiants',
        { ids: Array.from({ length: 51 }, () => randomUUID()).join(',') },
      ],
      ['une taille de page de 500', { taille: 500 }],
      ['une page négative', { page: -1 }],
      ['un code de catégorie invalide', { categorie: 'Outils Électriques' }],
    ])('refuse %s : 400', async (_cas, parametres) => {
      await http().get('/api/v1/produits').query(parametres).expect(400);
    });
  });

  // ---------- Modification (EF-02) ----------

  describe('PATCH /produits/:id', () => {
    it('modifie seulement les champs envoyés et incrémente la version', async () => {
      const produit = await creerProduit({ description: 'Manche en bois' });

      const reponse = await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send({ version: 1, prix: 5_000 })
        .expect(200);

      expect(reponse.body).toMatchObject({
        prix: 5_000,
        nom: produit.nom,
        description: 'Manche en bois',
        version: 2,
      });
      expect(new Date(reponse.body.modifieLe).getTime()).toBeGreaterThan(
        new Date(produit.modifieLe).getTime(),
      );
    });

    it('change la catégorie et efface la description avec null', async () => {
      const produit = await creerProduit({ description: 'À effacer' });

      const reponse = await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send({ version: 1, categorie: 'jardin', description: null })
        .expect(200);

      expect(reponse.body.categorie.code).toBe('jardin');
      expect(reponse.body.description).toBeNull();
    });

    it('une version dépassée : 409, rien n’est écrasé', async () => {
      const produit = await creerProduit();
      await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send({ version: 1, prix: 5_000 })
        .expect(200);

      const reponse = await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send({ version: 1, prix: 9_999 })
        .expect(409);

      expect(reponse.body.message).toContain('version 2');
      const relu = await http().get(`/api/v1/produits/${produit.id}`);
      expect(relu.body.prix).toBe(5_000);
    });

    it('deux gérants en même temps sur la même version : un seul gagne', async () => {
      const produit = await creerProduit();

      const reponses = await Promise.all(
        [6_000, 7_000].map((prix) =>
          http()
            .patch(`/api/v1/produits/${produit.id}`)
            .set(GERANT)
            .send({ version: 1, prix }),
        ),
      );

      expect(reponses.map((r) => r.status).sort((a, b) => a - b)).toEqual([
        200, 409,
      ]);
      const relu = await http().get(`/api/v1/produits/${produit.id}`);
      expect(relu.body.version).toBe(2);
    });

    it.each([
      ['sans champ à modifier', { version: 1 }, 400],
      ['sans version', { prix: 1 }, 400],
      ['avec un champ inconnu', { version: 1, prixx: 1 }, 400],
      [
        'avec une catégorie inconnue',
        { version: 1, categorie: 'inconnue' },
        400,
      ],
    ])('refuse une modification %s', async (_cas, corps, statut) => {
      const produit = await creerProduit();
      await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .set(GERANT)
        .send(corps)
        .expect(statut);
    });

    it('sans rôle : 401 ; produit inconnu : 404', async () => {
      const produit = await creerProduit();
      await http()
        .patch(`/api/v1/produits/${produit.id}`)
        .send({ version: 1, prix: 1 })
        .expect(401);
      await http()
        .patch(`/api/v1/produits/${randomUUID()}`)
        .set(GERANT)
        .send({ version: 1, prix: 1 })
        .expect(404);
    });
  });
});

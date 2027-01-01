import { randomUUID } from 'node:crypto';
import { Controller, Get, INestApplication } from '@nestjs/common';
import request from 'supertest';
import { App } from 'supertest/types.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';
import { FluxMemoire } from './outils/flux-memoire.js';

const TYPES = 'https://api.quincaillerie.example/problemes/';

/** Une route de test qui plante, pour vérifier la réponse 500. */
@Controller('test')
class ControleurQuiPlante {
  @Get('plantage')
  planter(): never {
    throw new Error('détail interne secret : mot de passe de la base');
  }
}

/**
 * Identifiant de corrélation, format des erreurs (RFC 9457), logs JSON et OpenAPI.
 * Même contrat qu'order-service : un client ou un outil les traite de la même façon.
 */
describe('Observabilité et erreurs (e2e)', () => {
  let app: INestApplication<App>;
  const journal = new FluxMemoire();
  const http = () => request(app.getHttpServer());

  beforeAll(async () => {
    app = await creerApplicationDeTest(journal, [ControleurQuiPlante]);
  });

  afterAll(async () => {
    await app.close();
  });

  // ---------- Identifiant de corrélation ----------

  describe('X-Correlation-Id', () => {
    it('est créé si l’appelant n’en donne pas', async () => {
      const reponse = await http().get('/api/v1/categories').expect(200);
      expect(reponse.headers['x-correlation-id']).toMatch(/^[0-9a-f-]{36}$/);
    });

    it('est conservé s’il est bien formé', async () => {
      const reponse = await http()
        .get('/api/v1/categories')
        .set('X-Correlation-Id', 'appel-gateway-1234');
      expect(reponse.headers['x-correlation-id']).toBe('appel-gateway-1234');
    });

    it('est remplacé s’il est mal formé (tentative d’injection dans les logs)', async () => {
      const reponse = await http()
        .get('/api/v1/categories')
        .set('X-Correlation-Id', 'fausse ligne {"log.level":"error"}');
      expect(reponse.headers['x-correlation-id']).toMatch(/^[0-9a-f-]{36}$/);
    });
  });

  it('n’annonce pas la technologie du serveur (X-Powered-By)', async () => {
    const reponse = await http().get('/api/v1/categories').expect(200);
    expect(reponse.headers['x-powered-by']).toBeUndefined();
  });

  // ---------- Problem Details ----------

  describe('Problem Details', () => {
    it('une donnée invalide liste les champs refusés, avec type, instance et correlationId', async () => {
      const reponse = await http()
        .post('/api/v1/produits')
        .set('X-Role', 'GERANT')
        .set('X-Correlation-Id', 'suivi-erreur-5678')
        .send({
          reference: 'mrt',
          nom: 'Marteau',
          prix: -1,
          categorie: 'outillage',
        })
        .expect(400)
        .expect('Content-Type', /application\/problem\+json/);

      expect(reponse.body).toMatchObject({
        type: `${TYPES}donnees-invalides`,
        title: 'Données invalides',
        status: 400,
        instance: '/api/v1/produits',
        correlationId: 'suivi-erreur-5678',
      });
      expect(
        reponse.body.erreurs.map((e: { champ: string }) => e.champ),
      ).toEqual(['prix', 'reference']);
    });

    it.each([
      [
        'sans rôle',
        () => http().post('/api/v1/produits').send({}),
        401,
        'non-authentifie',
      ],
      [
        'avec un autre rôle',
        () => http().post('/api/v1/produits').set('X-Role', 'CLIENT').send({}),
        403,
        'acces-refuse',
      ],
      [
        'sur un produit inconnu',
        () => http().get(`/api/v1/produits/${randomUUID()}`),
        404,
        'produit-introuvable',
      ],
      [
        'sur un identifiant mal formé',
        () => http().get('/api/v1/produits/pas-un-uuid'),
        400,
        'donnees-invalides',
      ],
    ])('%s : type stable', async (_cas, appel, statut, type) => {
      const reponse = await appel().expect(statut);
      expect(reponse.body.type).toBe(`${TYPES}${type}`);
      expect(reponse.headers['content-type']).toMatch(
        /application\/problem\+json/,
      );
    });

    it('une version périmée donne la version actuelle, pour relire sans deviner', async () => {
      const creation = await http()
        .post('/api/v1/produits')
        .set('X-Role', 'GERANT')
        .send({
          reference: 'OBS-' + randomUUID().slice(0, 6).toUpperCase(),
          nom: 'Pince',
          prix: 3_000,
          categorie: 'outillage',
        })
        .expect(201);
      const adresse = `/api/v1/produits/${creation.body.id}`;
      await http()
        .patch(adresse)
        .set('X-Role', 'GERANT')
        .send({ version: 1, prix: 3_100 })
        .expect(200);

      const reponse = await http()
        .patch(adresse)
        .set('X-Role', 'GERANT')
        .send({ version: 1, prix: 3_200 })
        .expect(409);

      expect(reponse.body).toMatchObject({
        type: `${TYPES}version-perimee`,
        versionActuelle: 2,
      });
    });

    it('une route inconnue et un JSON illisible répondent aussi en Problem Details', async () => {
      const inconnue = await http().get('/api/v1/inexistant').expect(404);
      const illisible = await http()
        .post('/api/v1/produits')
        .set('X-Role', 'GERANT')
        .set('Content-Type', 'application/json')
        .send('{ pas du json')
        .expect(400);

      expect(inconnue.headers['content-type']).toMatch(/problem\+json/);
      expect(illisible.body.type).toBe(`${TYPES}donnees-invalides`);
    });

    it('une erreur imprévue : 500 sans détail technique, trace dans les logs', async () => {
      const reponse = await http()
        .get('/api/v1/test/plantage')
        .set('X-Correlation-Id', 'plantage-3456')
        .expect(500);

      expect(reponse.body).toMatchObject({
        type: `${TYPES}erreur-interne`,
        title: 'Erreur interne',
        correlationId: 'plantage-3456',
      });
      expect(JSON.stringify(reponse.body)).not.toContain('secret');
      const trace = journal.lignes.find(
        (l) =>
          l.correlationId === 'plantage-3456' &&
          l.message === 'Erreur inattendue',
      );
      expect(trace).toBeDefined();
      expect(JSON.stringify(trace)).toContain('secret');
    });
  });

  // ---------- Logs JSON ----------

  describe('Logs JSON (ECS)', () => {
    it('la création d’un produit produit un log ECS avec le correlationId', async () => {
      const reference = 'LOG-' + randomUUID().slice(0, 6).toUpperCase();
      await http()
        .post('/api/v1/produits')
        .set('X-Role', 'GERANT')
        .set('X-Correlation-Id', 'log-produit-9012')
        .send({ reference, nom: 'Niveau', prix: 2_500, categorie: 'outillage' })
        .expect(201);

      const ligne = journal.lignes.find(
        (l) =>
          l.correlationId === 'log-produit-9012' &&
          String(l.message).startsWith('Produit créé'),
      );
      expect(ligne).toMatchObject({
        'log.level': 'info',
        'service.name': 'catalog-service',
        correlationId: 'log-produit-9012',
      });
      expect(ligne?.['@timestamp']).toEqual(expect.any(String));
      expect(String(ligne?.message)).toContain(reference);
    });

    it('chaque requête terminée est journalisée, sauf les sondes de santé', async () => {
      await http()
        .get('/api/v1/categories')
        .set('X-Correlation-Id', 'log-requete-3333')
        .expect(200);
      await http()
        .get('/actuator/health/liveness')
        .set('X-Correlation-Id', 'log-sonde-4444')
        .expect(200);

      expect(
        journal.lignes.some(
          (l) =>
            l.correlationId === 'log-requete-3333' &&
            l.message === 'request completed',
        ),
      ).toBe(true);
      expect(
        journal.lignes.some((l) => l.correlationId === 'log-sonde-4444'),
      ).toBe(false);
    });

    it('un jeton envoyé dans Authorization n’apparaît jamais dans les logs', async () => {
      await http()
        .get('/api/v1/categories')
        .set('Authorization', 'Bearer jeton-tres-secret-42')
        .set('Cookie', 'session=cookie-tres-secret-42')
        .expect(200);

      expect(journal.brut.join('\n')).not.toContain('tres-secret-42');
    });
  });

  // ---------- OpenAPI ----------

  describe('OpenAPI', () => {
    it('/v3/api-docs décrit les routes du catalogue, pas les sondes', async () => {
      const reponse = await http().get('/v3/api-docs').expect(200);

      expect(reponse.body.info.title).toBe('catalog-service');
      expect(Object.keys(reponse.body.paths)).toEqual(
        expect.arrayContaining([
          '/api/v1/produits',
          '/api/v1/produits/{id}',
          '/api/v1/categories',
        ]),
      );
      expect(Object.keys(reponse.body.paths)).not.toContain('/actuator/health');
      const enTetes = reponse.body.paths[
        '/api/v1/produits'
      ].post.parameters.map((p: { name: string }) => p.name);
      expect(enTetes).toContain('X-Role');
      expect(reponse.body.components.schemas.ProblemeVue).toBeDefined();
    });

    it('l’interface Swagger est disponible', async () => {
      await http().get('/swagger-ui').expect(200);
    });
  });
});

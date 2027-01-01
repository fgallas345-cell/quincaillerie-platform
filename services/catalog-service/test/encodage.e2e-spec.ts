import { randomUUID } from 'node:crypto';
import type { Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/**
 * Ce que le serveur accepte comme corps de requête : UTF-8 valide et 100 Ko au plus.
 *
 * Ces tests envoient des OCTETS exacts avec fetch, sur un vrai port : supertest, à qui
 * l'on donne un Buffer, ne l'envoie pas comme du JSON, ce qui fausserait le test.
 */
describe('Encodage et taille des corps (e2e)', () => {
  let app: INestApplication<App>;
  let adresse: string;

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    await app.listen(0);
    const { port } = (
      app.getHttpServer() as unknown as Server
    ).address() as AddressInfo;
    adresse = `http://127.0.0.1:${port}/api/v1/produits`;
  });

  afterAll(async () => {
    await app.close();
  });

  const corps = (nom: string) =>
    JSON.stringify({
      reference: 'ENC-' + randomUUID().slice(0, 6).toUpperCase(),
      nom,
      prix: 7_500,
      categorie: 'outillage',
    });

  const envoyer = (octets: Buffer) =>
    fetch(adresse, {
      method: 'POST',
      headers: { 'X-Role': 'GERANT', 'Content-Type': 'application/json' },
      // Uint8Array : le type attendu par fetch ; mêmes octets que le Buffer.
      body: new Uint8Array(octets),
    });

  it('un nom accentué envoyé en UTF-8 est enregistré intact', async () => {
    const reponse = await envoyer(Buffer.from(corps('Niveau à bulle'), 'utf8'));

    expect(reponse.status).toBe(201);
    expect((await reponse.json()).nom).toBe('Niveau à bulle');
  });

  it('un corps en Windows-1252 est refusé (400) au lieu d’enregistrer « Niveau � bulle »', async () => {
    // « à » en Windows-1252 = l'octet E0, invalide en UTF-8 : ce qu'envoient curl sous
    // Windows ou PowerShell 5.1 sans charset=utf-8.
    const reponse = await envoyer(
      Buffer.from(corps('Niveau à bulle'), 'latin1'),
    );

    expect(reponse.status).toBe(400);
    const probleme = await reponse.json();
    expect(probleme.type).toBe(
      'https://api.quincaillerie.example/problemes/donnees-invalides',
    );
    expect(probleme.detail).toContain('UTF-8');
  });

  it('un corps de plus de 100 Ko est refusé (413)', async () => {
    const reponse = await envoyer(
      Buffer.from(corps('x'.repeat(150_000)), 'utf8'),
    );

    expect(reponse.status).toBe(413);
  });
});

import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { DataSource } from 'typeorm';
import type { Publieur } from '../src/messagerie/connexion-rabbitmq.js';
import { MessageSortant } from '../src/messagerie/message-sortant.entity.js';
import { Outbox } from '../src/messagerie/outbox.js';
import { RelaisOutbox } from '../src/messagerie/relais-outbox.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';

/**
 * Le relais de l'outbox face à un RabbitMQ en panne (R-06), avec un publieur simulé qu'on
 * peut « couper » : rien n'est perdu, l'ordre est respecté, l'envoi reprend seul.
 */
describe('Relais de l’outbox (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;
  let outbox: Outbox;

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    base = app.get(DataSource);
    outbox = app.get(Outbox);
    // Le relais de l'application est arrêté : ce test pilote le sien, tour par tour.
    await app.get(RelaisOutbox).onApplicationShutdown();
  });

  afterAll(async () => {
    await app.close();
  });

  class PublieurSimule implements Publieur {
    enPanne = false;
    readonly publies: string[] = [];
    publier(type: string, corps: Buffer): Promise<void> {
      if (this.enPanne) {
        return Promise.reject(new Error('Connection refused'));
      }
      this.publies.push(JSON.parse(corps.toString('utf8')).eventId as string);
      return Promise.resolve();
    }
  }

  async function ecrire(n: number): Promise<string[]> {
    const ids: string[] = [];
    for (let i = 0; i < n; i++) {
      await base.transaction((manager) =>
        outbox.enregistrer(
          manager,
          'paiement.reussi',
          { commandeId: randomUUID(), paiementId: randomUUID() },
          'relais-test',
        ),
      );
      const [derniere] = await base
        .getRepository(MessageSortant)
        .find({ order: { numero: 'DESC' }, take: 1 });
      ids.push(derniere.id);
    }
    return ids;
  }

  it('RabbitMQ en panne : les messages attendent, l’échec est noté, puis tout part dans l’ordre', async () => {
    const publieur = new PublieurSimule();
    const relais = new RelaisOutbox(base, publieur);
    await relais.publierEnAttente(); // vide ce qui resterait d'autres tests
    const ids = await ecrire(3);

    publieur.enPanne = true;
    expect(await relais.publierEnAttente()).toBe(0);
    expect(await relais.publierEnAttente()).toBe(0);

    const premier = await base
      .getRepository(MessageSortant)
      .findOneByOrFail({ id: ids[0] });
    expect(premier.publieLe).toBeNull();
    expect(premier.tentatives).toBe(2);
    expect(premier.derniereErreur).toBe('Connection refused');

    publieur.enPanne = false;
    expect(await relais.publierEnAttente()).toBe(3);
    expect(publieur.publies).toEqual(ids);
    for (const id of ids) {
      expect(
        (await base.getRepository(MessageSortant).findOneByOrFail({ id }))
          .publieLe,
      ).not.toBeNull();
    }
  });

  it('l’outbox refuse d’écrire hors d’une transaction', async () => {
    await expect(
      outbox.enregistrer(base.manager, 'paiement.reussi', {}, 'relais-test'),
    ).rejects.toThrow(/doit être écrit dans une transaction/);
  });
});

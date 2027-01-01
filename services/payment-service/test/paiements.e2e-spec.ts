import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { DataSource } from 'typeorm';
import { Paiement } from '../src/paiements/paiement.entity.js';
import { Remboursement } from '../src/paiements/remboursement.entity.js';
import { MOTIF_REFUS } from '../src/paiements/simulation.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';
import { violations } from './outils/contrats.js';
import { FluxMemoire } from './outils/flux-memoire.js';
import { pause, RabbitmqDeTest } from './outils/rabbitmq-de-test.js';

/**
 * Le paiement simulé de bout en bout, sur un vrai PostgreSQL et un vrai RabbitMQ avec la
 * topologie de production : le test joue order-service (il publie paiement.demande et
 * remboursement.demande dans commerce.events) et lit les réponses.
 */
describe('Paiements par messages (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;
  let rabbit: RabbitmqDeTest;
  const journal = new FluxMemoire();

  beforeAll(async () => {
    app = await creerApplicationDeTest(journal);
    base = app.get(DataSource);
    rabbit = await RabbitmqDeTest.ouvrir();
  });

  afterAll(async () => {
    await rabbit.fermer();
    await app.close();
  });

  const paiementDe = (commandeId: string) =>
    base.getRepository(Paiement).findOneBy({ commandeId });

  async function attendrePaiement(commandeId: string): Promise<Paiement> {
    const limite = Date.now() + 10_000;
    while (Date.now() < limite) {
      const paiement = await paiementDe(commandeId);
      if (paiement !== null) {
        return paiement;
      }
      await pause(100);
    }
    throw new Error(`Aucun paiement pour ${commandeId}`);
  }

  async function attendreTraite(eventId: string): Promise<void> {
    const limite = Date.now() + 10_000;
    while (Date.now() < limite) {
      const lignes: unknown[] = await base.query(
        'SELECT 1 FROM evenement_traite WHERE event_id = $1',
        [eventId],
      );
      if (lignes.length === 1) {
        return;
      }
      await pause(100);
    }
    throw new Error(`Événement ${eventId} non traité`);
  }

  function demander(
    commandeId: string,
    telephone: string,
    options: { eventId?: string; correlationId?: string } = {},
  ): string {
    return rabbit.publier(
      'paiement.demande',
      { commandeId, montant: 9_000, telephone },
      options,
    );
  }

  it('R-01 : un numéro ordinaire est payé, paiement.reussi conforme au contrat', async () => {
    const commandeId = randomUUID();

    demander(commandeId, '770000001', { correlationId: 'paiement-r01-0001' });

    const reponse = await rabbit.attendreReponse(commandeId);
    expect(violations('paiement.reussi', reponse)).toEqual([]);
    expect(reponse.type).toBe('paiement.reussi');
    // Le correlationId de la commande suit jusqu'à la réponse.
    expect(reponse.correlationId).toBe('paiement-r01-0001');
    const paiement = await paiementDe(commandeId);
    expect(paiement).toMatchObject({
      id: (reponse.data as { paiementId: string }).paiementId,
      statut: 'REUSSI',
      montant: 9_000,
      // Donnée personnelle : seuls les deux derniers chiffres sont gardés.
      telephoneMasque: '*******01',
      motif: null,
    });
  });

  it('R-02 : un numéro en 00 est refusé, paiement.echoue conforme avec son motif', async () => {
    const commandeId = randomUUID();

    demander(commandeId, '770000000');

    const reponse = await rabbit.attendreReponse(commandeId);
    expect(violations('paiement.echoue', reponse)).toEqual([]);
    expect(reponse.data).toEqual({ commandeId, motif: MOTIF_REFUS });
    expect(await paiementDe(commandeId)).toMatchObject({
      statut: 'ECHOUE',
      motif: MOTIF_REFUS,
    });
  });

  it('R-03 : un numéro en 99 reste sans réponse, le paiement attend', async () => {
    const commandeId = randomUUID();

    demander(commandeId, '770000099');

    expect((await attendrePaiement(commandeId)).statut).toBe('EN_ATTENTE');
    // Rien n'est publié : order-service annulera la commande après 15 min (étape 4.5).
    expect(await rabbit.reponsesPendant(commandeId, 2_000)).toEqual([]);
  });

  it('R-05 : le même message livré deux fois ne paie qu’une fois', async () => {
    const commandeId = randomUUID();
    const eventId = randomUUID();

    demander(commandeId, '770000001', { eventId });
    demander(commandeId, '770000001', { eventId });

    await rabbit.attendreReponse(commandeId);
    expect(await rabbit.reponsesPendant(commandeId, 2_000)).toHaveLength(1);
    expect(await base.getRepository(Paiement).countBy({ commandeId })).toBe(1);
  });

  it('une seconde demande pour la même commande (autre eventId) est ignorée', async () => {
    const commandeId = randomUUID();
    demander(commandeId, '770000001');
    await rabbit.attendreReponse(commandeId);

    const seconde = demander(commandeId, '770000001');

    await attendreTraite(seconde);
    expect(await rabbit.reponsesPendant(commandeId, 1_000)).toHaveLength(1);
    expect(await base.getRepository(Paiement).countBy({ commandeId })).toBe(1);
  });

  it('R-04 : remboursement.demande rembourse le paiement, une seule fois', async () => {
    const commandeId = randomUUID();
    demander(commandeId, '770000001');
    const reponse = await rabbit.attendreReponse(commandeId);
    const paiementId = (reponse.data as { paiementId: string }).paiementId;
    const eventId = randomUUID();

    rabbit.publier(
      'remboursement.demande',
      { commandeId, paiementId },
      { eventId },
    );
    rabbit.publier(
      'remboursement.demande',
      { commandeId, paiementId },
      { eventId },
    );
    const autre = rabbit.publier('remboursement.demande', {
      commandeId,
      paiementId,
    });

    await attendreTraite(autre);
    await attendreTraite(eventId);
    expect((await paiementDe(commandeId))?.statut).toBe('REMBOURSE');
    const remboursements = await base
      .getRepository(Remboursement)
      .findBy({ paiementId });
    expect(remboursements).toHaveLength(1);
    expect(remboursements[0].montant).toBe(9_000);
  });

  it('un remboursement d’un paiement inconnu part dans la file morte', async () => {
    const paiementId = randomUUID();

    rabbit.publier('remboursement.demande', {
      commandeId: randomUUID(),
      paiementId,
    });

    expect(await rabbit.attendreFileMorte(paiementId)).toContain(paiementId);
  });

  it('un message illisible part dans la file morte sans bloquer les suivants', async () => {
    const marqueur = `illisible-${randomUUID()}`;
    rabbit.publierBrut(
      'paiement.demande',
      Buffer.from(`pas du JSON ${marqueur}`),
    );
    const commandeId = randomUUID();

    demander(commandeId, '770000001');

    expect(await rabbit.attendreFileMorte(marqueur)).toContain(marqueur);
    expect((await rabbit.attendreReponse(commandeId)).type).toBe(
      'paiement.reussi',
    );
  });

  it('les logs portent le correlationId du message et jamais le téléphone complet', async () => {
    const commandeId = randomUUID();
    const telephone = '+221771234501';

    demander(commandeId, telephone, { correlationId: 'paiement-logs-0009' });
    await rabbit.attendreReponse(commandeId);

    const lignes = journal.lignes.filter(
      (l) =>
        String(l.message).includes(commandeId) ||
        l.correlationId === 'paiement-logs-0009',
    );
    const traitement = journal.lignes.find(
      (l) =>
        l.correlationId === 'paiement-logs-0009' &&
        String(l.message).includes('REUSSI'),
    );
    expect(traitement).toBeDefined();
    expect(String(traitement?.message)).toContain('***********01');
    expect(lignes.length).toBeGreaterThan(0);
    // Sur TOUTES les lignes de log du service, pas seulement celles de ce test.
    expect(journal.brut.some((ligne) => ligne.includes('771234501'))).toBe(
      false,
    );
  });
});

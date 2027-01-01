import { randomUUID } from 'node:crypto';
import { INestApplication } from '@nestjs/common';
import { App } from 'supertest/types.js';
import { DataSource } from 'typeorm';
import { EN_TETE_TENTATIVE } from '../src/messagerie/connexion-rabbitmq.js';
import { Paiement } from '../src/paiements/paiement.entity.js';
import { PaiementsService } from '../src/paiements/paiements.service.js';
import { creerApplicationDeTest } from './outils/application-de-test.js';
import { DELAI_ATTENTE_TESTS_MS } from './outils/constantes.js';
import { RabbitmqDeTest } from './outils/rabbitmq-de-test.js';

/**
 * Nouvelles tentatives espacées (ADR-0010), sur la vraie topologie : un échec passager repasse
 * par payment-service.evenements.attente (délai raccourci à 500 ms par une politique de test).
 * Le service est le vrai, « espionné » pour faire échouer un appel (base indisponible).
 */
describe('Nouvelles tentatives espacées (e2e)', () => {
  let app: INestApplication<App>;
  let base: DataSource;
  let rabbit: RabbitmqDeTest;
  let paiements: PaiementsService;

  beforeAll(async () => {
    app = await creerApplicationDeTest();
    base = app.get(DataSource);
    paiements = app.get(PaiementsService);
    rabbit = await RabbitmqDeTest.ouvrir();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  afterAll(async () => {
    await rabbit.fermer();
    await app.close();
  });

  it('un échec passager est retenté après le délai, sans perte ni double paiement', async () => {
    const espion = vi
      .spyOn(paiements, 'traiterPaiementDemande')
      .mockRejectedValueOnce(new Error('Base indisponible (simulation)'));
    const commandeId = randomUUID();
    const envoi = Date.now();

    rabbit.publier('paiement.demande', {
      commandeId,
      montant: 9_000,
      telephone: '770000001',
    });

    const reponse = await rabbit.attendreReponse(commandeId, 15_000);
    expect(reponse.type).toBe('paiement.reussi');
    expect(Date.now() - envoi).toBeGreaterThanOrEqual(DELAI_ATTENTE_TESTS_MS);
    expect(espion).toHaveBeenCalledTimes(2);
    expect(await base.getRepository(Paiement).countBy({ commandeId })).toBe(1);
  });

  it('après 5 tentatives, le message va dans la file morte avec son compteur', async () => {
    const espion = vi
      .spyOn(paiements, 'traiterRemboursementDemande')
      .mockRejectedValue(new Error('Base indisponible (simulation)'));
    const paiementId = randomUUID();

    rabbit.publier('remboursement.demande', {
      commandeId: randomUUID(),
      paiementId,
    });

    const mort = await rabbit.attendreMessageMort(paiementId, 20_000);
    expect(mort.entetes[EN_TETE_TENTATIVE]).toBe(5);
    // 1 essai + 5 nouvelles tentatives.
    expect(espion).toHaveBeenCalledTimes(6);
  });
});

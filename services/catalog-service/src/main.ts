import { NestFactory } from '@nestjs/core';
import { AppModule } from './app.module.js';
import { configurerApplication, OPTIONS_CREATION } from './app.setup.js';
import { lirePort } from './config/port.js';
import {
  creerJournalDeDemarrage,
  JournalNestDeDemarrage,
} from './observabilite/journalisation.js';

/**
 * Journal JSON disponible dès la première ligne : même si le démarrage échoue (base
 * injoignable, configuration invalide), tout sort en JSON ECS, lisible par les outils.
 */
const journalDeDemarrage = creerJournalDeDemarrage(process.env);

/** Point d'entrée de catalog-service : produits, catégories, prix. */
async function demarrer(): Promise<void> {
  // Lu avant de créer l'application : une configuration invalide arrête tout de suite,
  // avec un message clair, au lieu d'un échec plus tard et plus obscur.
  const port = lirePort(process.env);
  const app = await NestFactory.create(AppModule, {
    ...OPTIONS_CREATION,
    logger: new JournalNestDeDemarrage(journalDeDemarrage),
    // En cas d'échec, Nest lève l'erreur au lieu d'arrêter le processus lui-même :
    // on la journalise ci-dessous.
    abortOnError: false,
  });
  // Bascule sur le logger complet (avec le correlationId de chaque requête).
  configurerApplication(app);
  await app.listen(port);
}

demarrer().catch((erreur: unknown) => {
  journalDeDemarrage.fatal({ err: erreur }, 'Démarrage impossible');
  // Code 1 : Docker et Kubernetes voient l'échec et appliquent leur politique de relance.
  process.exitCode = 1;
});

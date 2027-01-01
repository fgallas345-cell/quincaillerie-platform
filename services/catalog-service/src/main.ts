import { NestFactory } from '@nestjs/core';
import { AppModule } from './app.module.js';
import { configurerApplication } from './app.setup.js';
import { lirePort } from './config/port.js';

/** Point d'entrée de catalog-service : produits, catégories, prix. */
async function demarrer(): Promise<void> {
  // Lu avant de créer l'application : une configuration invalide arrête tout de suite,
  // avec un message clair, au lieu d'un échec plus tard et plus obscur.
  const port = lirePort(process.env);
  const app = await NestFactory.create(AppModule);
  configurerApplication(app);
  await app.listen(port);
}

await demarrer();

import { readFile } from 'node:fs/promises';
import {
  PostgreSqlContainer,
  StartedPostgreSqlContainer,
} from '@testcontainers/postgresql';
import {
  RabbitMQContainer,
  StartedRabbitMQContainer,
} from '@testcontainers/rabbitmq';
import { connect } from 'amqplib';
import { DataSource } from 'typeorm';
import type { TestProject } from 'vitest/node';
import { ConfigBaseDeDonnees } from '../../src/config/base-de-donnees.js';
import { creerOptionsBase } from '../../src/base-de-donnees/options.js';
import { FILE_PRODUITS_CREES } from './constantes.js';

export interface RabbitmqDeTest {
  hote: string;
  port: number;
  utilisateur: string;
  motDePasse: string;
}

/**
 * Exécuté UNE fois avant tous les tests de bout en bout (globalSetup de Vitest) : un vrai
 * PostgreSQL (migrations appliquées une fois) et un vrai RabbitMQ avec la VRAIE topologie
 * (infra/rabbitmq/definitions.json), mêmes images qu'en local. Les fichiers de test, lancés en
 * parallèle, n'ont plus qu'à s'y connecter.
 */
let postgres: StartedPostgreSqlContainer | undefined;
let rabbitmq: StartedRabbitMQContainer | undefined;

export async function setup(projet: TestProject): Promise<void> {
  [postgres, rabbitmq] = await Promise.all([
    new PostgreSqlContainer('postgres:18.7-alpine').start(),
    new RabbitMQContainer('rabbitmq:4.4.2-management-alpine').start(),
  ]);
  const config: ConfigBaseDeDonnees = {
    hote: postgres.getHost(),
    port: postgres.getPort(),
    nom: postgres.getDatabase(),
    utilisateur: postgres.getUsername(),
    motDePasse: postgres.getPassword(),
  };

  const source = new DataSource({
    ...creerOptionsBase(config),
    migrationsRun: false,
  });
  await source.initialize();
  await source.runMigrations();
  await source.destroy();

  // Identifiants par défaut du module Testcontainers (utilisateur de test, jetable).
  const rabbit: RabbitmqDeTest = {
    hote: rabbitmq.getHost(),
    port: rabbitmq.getMappedPort(5672),
    utilisateur: 'guest',
    motDePasse: 'guest',
  };
  const reponse = await fetch(
    `http://${rabbit.hote}:${rabbitmq.getMappedPort(15672)}/api/definitions`,
    {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        authorization: `Basic ${Buffer.from(`${rabbit.utilisateur}:${rabbit.motDePasse}`).toString('base64')}`,
      },
      body: await readFile(
        new URL('../../../../infra/rabbitmq/definitions.json', import.meta.url),
      ),
    },
  );
  if (!reponse.ok) {
    throw new Error(
      `Import de la topologie refusé : ${reponse.status} ${await reponse.text()}`,
    );
  }

  // File de test : reçoit les produit.cree, pour que les tests les lisent.
  const connexion = await connect({
    protocol: 'amqp',
    hostname: rabbit.hote,
    port: rabbit.port,
    username: rabbit.utilisateur,
    password: rabbit.motDePasse,
  });
  const canal = await connexion.createChannel();
  await canal.assertQueue(FILE_PRODUITS_CREES, {
    durable: true,
    arguments: { 'x-queue-type': 'quorum' },
  });
  await canal.bindQueue(FILE_PRODUITS_CREES, 'commerce.events', 'produit.cree');
  await connexion.close();

  // Transmet les connexions aux fichiers de test (ils tournent dans d'autres processus).
  projet.provide('baseDeTest', config);
  projet.provide('rabbitmqDeTest', rabbit);
}

export async function teardown(): Promise<void> {
  await Promise.all([postgres?.stop(), rabbitmq?.stop()]);
}

declare module 'vitest' {
  export interface ProvidedContext {
    baseDeTest: ConfigBaseDeDonnees;
    rabbitmqDeTest: RabbitmqDeTest;
  }
}

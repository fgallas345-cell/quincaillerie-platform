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
import { DELAI_ATTENTE_TESTS_MS, FILE_REPONSES } from './constantes.js';

export interface RabbitmqDeTest {
  hote: string;
  port: number;
  utilisateur: string;
  motDePasse: string;
}

/**
 * Exécuté UNE fois avant tous les tests de bout en bout (globalSetup de Vitest) : un vrai
 * PostgreSQL et un vrai RabbitMQ dans Docker, mêmes images qu'en local. RabbitMQ reçoit la
 * VRAIE topologie (infra/rabbitmq/definitions.json), par la même API que le conteneur
 * rabbitmq-topologie de Docker Compose : les tests vérifient les files et les liaisons de
 * production, pas une copie.
 */
let postgres: StartedPostgreSqlContainer | undefined;
let rabbitmq: StartedRabbitMQContainer | undefined;

export async function setup(projet: TestProject): Promise<void> {
  [postgres, rabbitmq] = await Promise.all([
    new PostgreSqlContainer('postgres:18.7-alpine').start(),
    new RabbitMQContainer('rabbitmq:4.4.2-management-alpine').start(),
  ]);

  const base: ConfigBaseDeDonnees = {
    hote: postgres.getHost(),
    port: postgres.getPort(),
    nom: postgres.getDatabase(),
    utilisateur: postgres.getUsername(),
    motDePasse: postgres.getPassword(),
  };
  const source = new DataSource({
    ...creerOptionsBase(base),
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
  const definitions = await readFile(
    new URL('../../../../infra/rabbitmq/definitions.json', import.meta.url),
  );
  const reponse = await fetch(
    `http://${rabbit.hote}:${rabbitmq.getMappedPort(15672)}/api/definitions`,
    {
      method: 'POST',
      headers: {
        'content-type': 'application/json',
        authorization: `Basic ${Buffer.from(`${rabbit.utilisateur}:${rabbit.motDePasse}`).toString('base64')}`,
      },
      body: definitions,
    },
  );
  if (!reponse.ok) {
    throw new Error(
      `Import de la topologie refusé : ${reponse.status} ${await reponse.text()}`,
    );
  }

  // Délai de la file d'attente raccourci pour des tests rapides (10 s en vrai). Une POLITIQUE
  // plutôt qu'une autre topologie : les files restent celles de definitions.json, et quand
  // argument et politique fixent tous deux un délai, RabbitMQ applique le plus court.
  const politique = await fetch(
    `http://${rabbit.hote}:${rabbitmq.getMappedPort(15672)}/api/policies/%2F/tests-attente-courte`,
    {
      method: 'PUT',
      headers: {
        'content-type': 'application/json',
        authorization: `Basic ${Buffer.from(`${rabbit.utilisateur}:${rabbit.motDePasse}`).toString('base64')}`,
      },
      body: JSON.stringify({
        pattern: '^payment-service\\.evenements\\.attente$',
        definition: { 'message-ttl': DELAI_ATTENTE_TESTS_MS },
        'apply-to': 'queues',
        priority: 10,
      }),
    },
  );
  if (!politique.ok) {
    throw new Error(`Politique de test refusée : ${politique.status}`);
  }

  // La file de test, liée aux deux réponses possibles d'un paiement.
  const connexion = await connect(
    `amqp://guest:guest@${rabbit.hote}:${rabbit.port}`,
  );
  const canal = await connexion.createChannel();
  await canal.assertQueue(FILE_REPONSES, {
    durable: true,
    arguments: { 'x-queue-type': 'quorum' },
  });
  await canal.bindQueue(FILE_REPONSES, 'commerce.events', 'paiement.reussi');
  await canal.bindQueue(FILE_REPONSES, 'commerce.events', 'paiement.echoue');
  await connexion.close();

  projet.provide('baseDeTest', base);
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

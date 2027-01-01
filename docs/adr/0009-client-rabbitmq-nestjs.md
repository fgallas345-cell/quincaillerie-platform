# ADR-0009 : amqplib pour RabbitMQ dans les services NestJS

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

payment-service (NestJS) consomme `paiement.demande` et `remboursement.demande`, et publie ses
réponses par une outbox (ADR-0008). Il lui faut un client RabbitMQ qui permette :

- la publication avec **accusé de réception** (publisher confirms), sans quoi l'outbox ne peut
  pas savoir qu'un message est enregistré ;
- l'accusé de réception **manuel** côté consommateur (traité, file morte, nouvelle livraison) ;
- la **reprise automatique** après une coupure, et un démarrage même si RabbitMQ est arrêté,
  comme les services Spring Boot ;
- l'enveloppe et les clés de routage des contrats (`contracts/`), pas un format imposé.

Candidats au 1er janvier 2027 :

| | `amqplib` 2.4 | `amqp-connection-manager` 5.0 | `@golevelup/nestjs-rabbitmq` 9.3 | `@nestjs/microservices` (RMQ) |
|---|---|---|---|---|
| Dépendances | aucune | 3, dont `@types/chai-as-promised` **à l'exécution** | `lodash`, amqplib **0.10**, amqp-connection-manager | — |
| Accusés de réception (publication) | oui (`ConfirmChannel`) | oui | oui | non étudié (écarté pour son format) |
| Reprise automatique | oui, intégrée (option `recovery`) | oui | oui | non étudié |
| Format des messages | libre | libre | libre | impose `{ pattern, data }` |

## Décision

**`amqplib`**, le client de référence (licence MIT), utilisé directement. Une seule classe,
`ConnexionRabbitmq`, l'enveloppe : connexion avec la reprise intégrée (`waitForConnect: false`
pour démarrer sans RabbitMQ), une fonction `setup` qui recrée les canaux à chaque reconnexion,
un canal de publication avec accusés, un canal de consommation (`prefetch` 10).

- Identifiants passés sous forme d'objet, jamais dans une URL : rien à encoder, et rien qui
  puisse finir dans un log.
- Version choisie publiée depuis au moins deux semaines (2.4.4 plutôt que 2.4.5, dont la seule
  correction concerne les identifiants non-ASCII dans une URL, que nous n'utilisons pas).
  Dependabot propose ensuite les mises à jour.

## Conséquences

- Zéro dépendance ajoutée à l'image, hors amqplib lui-même.
- La reprise est celle d'amqplib ; le câblage (canaux, accusés, file morte, relais de l'outbox)
  est dans notre code : lisible, testé de bout en bout sur un vrai RabbitMQ avec la topologie
  de production.
- Le prochain service NestJS qui parle à RabbitMQ reprend `src/messagerie/` tel quel ; s'il y en
  a plusieurs, ce dossier deviendra une bibliothèque partagée du monorepo.
- **Mise à jour (lot 4, étape 6 B)** : catalog-service publie `produit.cree` ; il a reçu une COPIE
  de l'outbox et du relais, et une connexion réduite à la publication. La bibliothèque partagée est
  reportée, et c'est une dette assumée : elle oblige à construire les images Docker depuis la
  racine du dépôt (et non plus depuis le dossier du service), ce qui touche les Dockerfile, la CI
  et Compose. À traiter dans une étape dédiée, avant un troisième service NestJS.

## Options écartées

- **`@nestjs/microservices` (transport RMQ)** : impose son propre format de message
  (`{ pattern, data }`), incompatible avec l'enveloppe de nos contrats. Cela suffit à
  l'écarter ; ses autres capacités n'ont pas été étudiées.
- **`@golevelup/nestjs-rabbitmq`** : pratique (décorateurs), mais tire `lodash` et une ancienne
  version d'amqplib (0.10), sans la reprise intégrée de la 2.x.
- **`amqp-connection-manager`** : apporte une reprise que amqplib 2.x fait désormais lui-même,
  et déclare un paquet de typage de tests comme dépendance d'exécution, signe d'une
  maintenance peu rigoureuse.

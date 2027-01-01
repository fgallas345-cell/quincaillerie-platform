# ADR-0007 : RabbitMQ 4, files quorum et topologie décrite en code

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

Les services échangent par événements (cahier des charges) : un exchange `topic` nommé
`commerce.events`, 3 nouvelles tentatives puis une file morte (dead-letter queue) en cas
d'échec, et aucun message perdu si RabbitMQ redémarre (R-06). RabbitMQ a été préféré à Kafka :
plus simple à lancer en local, et suffisant pour ce volume.

## Décision

- **RabbitMQ 4.4.2** (`rabbitmq:4.4.2-management-alpine`), avec l'interface d'administration.
- **Une file par service consommateur** (`order-service.evenements`, `inventory-service.evenements`,
  `payment-service.evenements`), liée à `commerce.events` pour les seuls types qu'il consomme.
  La clé de routage est le nom du type.
- **Files quorum** : durables, répliquables, et elles comptent les livraisons de chaque message.
  En RabbitMQ 4, les files classiques répliquées n'existent plus.
- **Nouvelles tentatives et file morte** : `x-delivery-limit: 4` (1 livraison et 3 nouvelles
  tentatives), puis le message part dans `<file>.dlq` par l'exchange `commerce.events.dlx`.
  `x-dead-letter-strategy: at-least-once` et `x-overflow: reject-publish` : le transfert vers la
  file morte ne peut pas perdre le message. Ces relivraisons immédiates ne sont plus qu'un filet
  de sécurité : les nouvelles tentatives normales sont espacées par une file `<file>.attente`
  (ADR-0010).
- **Topologie décrite en code** : `infra/rabbitmq/definitions.json`, versionné et relu en pull
  request. Un test (`contracts/`) vérifie qu'elle correspond exactement aux producteurs et
  consommateurs déclarés dans les contrats.
- **Import après le démarrage**, par le conteneur à usage unique `rabbitmq-topologie` (appel à
  l'API d'administration), et non au démarrage de RabbitMQ.
- L'utilisateur vient de `.env` (`RABBITMQ_USER`, `RABBITMQ_PASSWORD`) ; `guest` ne peut pas se
  connecter par le réseau.

## Conséquences

- Les services n'ont pas à déclarer la topologie eux-mêmes : ils se connectent à des files qui
  existent déjà, et ils démarrent après `rabbitmq-topologie`
  (`condition: service_completed_successfully`).
- Une file morte qui se remplit est visible dans l'interface (http://localhost:15672) ; son
  traitement (relancer, corriger) reste manuel en V1.

## Options écartées

- **Charger les définitions au démarrage de RabbitMQ** (`definitions.local.path`) : essayé. Dans
  ce cas, RabbitMQ ne crée pas l'utilisateur par défaut, et plus personne ne peut se connecter.
  Mettre l'utilisateur dans `definitions.json` mettrait un mot de passe dans Git.
- **Chaque service déclare ses files au démarrage** : la topologie serait éparpillée dans le code
  de 4 services, et un service mal configuré pourrait créer une file aux mauvais réglages.
- **Files classiques** : pas de limite de livraisons native, et pas de réplication en RabbitMQ 4.

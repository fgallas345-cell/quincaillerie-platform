# ADR-0010 : Nouvelles tentatives espacées par une file d'attente RabbitMQ

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

Un consommateur peut échouer pour une raison passagère : base redémarrée, conflit de verrou qui
persiste, réseau coupé quelques secondes. Jusqu'ici (ADR-0007), le message était remis dans sa file
**aussitôt**, relivré jusqu'à 4 fois en quelques millisecondes, puis envoyé dans la file morte. Une
base indisponible 10 secondes suffisait donc à envoyer des messages sains en file morte, où un
humain devait les rejouer à la main.

Il faut des nouvelles tentatives **espacées**, identiques dans les services Spring Boot et NestJS.

## Décision

Chaque service a une file **`<service>.evenements.attente`** (quorum, `x-message-ttl: 10000`,
dead-letter vers l'exchange par défaut `""` avec la clé `<service>.evenements`). Sur un échec
passager, le consommateur :

1. copie le message dans la file d'attente, avec l'en-tête `tentative` augmenté de 1 ;
2. attend l'accusé de réception de RabbitMQ pour cette copie ;
3. seulement ensuite, retire l'original de sa file.

Au bout de 10 secondes, RabbitMQ renvoie la copie dans la file du service, qui la retraite. Après
**5 tentatives** (`messagerie.tentatives-max`, `PAYMENT_TENTATIVES_MAX`), le message part dans la file
morte, avec son compteur. Un message **invalide** (illisible, type inconnu, champ absent) y part
toujours directement, sans tentative.

Vérifié dans RabbitMQ 4.4.2 avant d'écrire le code : une file quorum à durée de vie renvoie bien ses
messages par l'exchange par défaut, avec leurs en-têtes (raison `expired` dans `x-death`).

## Conséquences

- Une panne d'environ 3 minutes est absorbée sans intervention (5 × 10 s d'attente, plus le temps de
  chaque essai). Vérifié dans Compose : inventory-db arrêtée 78 s pendant une commande, commande
  CONFIRMEE au retour de la base, file morte vide.
- Pendant l'attente, le consommateur reste libre pour les autres messages, et le message survit à un
  redémarrage du service : il est dans RabbitMQ, pas en mémoire.
- Tout se voit dans l'interface d'administration : nombre de messages en attente par service.
- La copie est confirmée avant le retrait de l'original : un doublon reste possible (panne entre les
  deux), il est absorbé par l'idempotence (ADR-0008). Aucune perte possible.
- Si même la copie échoue (RabbitMQ injoignable), le message est relivré aussitôt : `x-delivery-limit: 4`
  reste le filet de sécurité (ADR-0007).
- Délai fixe de 10 s, et non croissant : des durées différentes par message bloqueraient la file (une
  file ne fait expirer que le message en tête). Un délai croissant demanderait une file par palier.
- Les tests gardent le mécanisme réel avec un délai de 500 ms : par une politique RabbitMQ pour
  payment-service (qui importe la vraie topologie), par la déclaration de test pour les services Java.

## Options écartées

- **Nouvel essai en mémoire** (`Thread.sleep`, retry de Spring) : bloque le consommateur pendant
  l'attente, et le message est perdu pour cet essai si le service redémarre.
- **Plugin « delayed message exchange »** : plugin à installer et à maintenir en plus de RabbitMQ,
  pour un besoin couvert par une fonction standard (durée de vie et file morte).
- **Délai par message** (`expiration`) : croissant possible, mais les messages courts restent bloqués
  derrière un message long en tête de file.

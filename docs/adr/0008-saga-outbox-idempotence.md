# ADR-0008 : Saga orchestrée par order-service, outbox et consommateurs idempotents

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

Passer une commande touche trois services (commande, stock, paiement), chacun avec sa base
(ADR-0003). Il n'y a donc pas de transaction commune : si le paiement échoue, il faut libérer le
stock réservé. Les messages peuvent être perdus (RabbitMQ arrêté, R-06), livrés deux fois (R-05)
ou dans le désordre. Le cahier des charges impose l'outbox, l'idempotence et le traitement de
l'ordre non garanti.

## Décision

**Saga orchestrée par order-service.** order-service est le seul à changer le statut d'une
commande, et il refuse toute transition absente du cycle de vie. Il réagit à chaque réponse
(`stock.reserve`, `paiement.echoue`...) en publiant la demande suivante, ou l'action inverse :

| order-service reçoit | Il passe la commande en | Il publie |
|---|---|---|
| (création) | EN_ATTENTE | `commande.creee` |
| `stock.reserve` | STOCK_RESERVE | `paiement.demande` |
| `stock.refuse` | ANNULEE | — |
| `paiement.reussi` | CONFIRMEE | `commande.confirmee` |
| `paiement.echoue` | ANNULEE | `commande.annulee` (libère le stock) |
| `paiement.reussi` sur une commande ANNULEE | reste ANNULEE | `remboursement.demande` (R-04) |
| `stock.reserve` sur une commande ANNULEE | reste ANNULEE | `commande.annulee` (libère une réservation arrivée trop tard) |
| 15 min sans paiement (tâche planifiée, chaque minute) | STOCK_RESERVE → ANNULEE | `commande.annulee` (R-03) |
| annulation par le client ou le gérant (`POST /commandes/{id}/annulation`) | EN_ATTENTE ou STOCK_RESERVE → ANNULEE | `commande.annulee` (EF-08) |
| `paiement.reussi` d'un **autre** paiement sur une commande payée | inchangé | `remboursement.demande` (le second paiement est rendu) |

Toute autre réponse, dans un statut où elle n'a plus de sens (doublon avec un autre eventId,
réponse tardive), est ignorée et journalisée. Une réponse impossible (`paiement.reussi` sur une
commande EN_ATTENTE, commande inconnue) part dans la file morte, pour qu'un humain l'examine.

inventory-service termine la réservation : `commande.confirmee` fait sortir le stock (physique et
réservé baissent ensemble, R-01 : une seule fois), `commande.annulee` le libère (R-02).

**Outbox.** Un service n'envoie jamais un message directement à RabbitMQ pendant qu'il écrit en
base. Il écrit le message dans une table `outbox`, **dans la même transaction** que la donnée.
Une tâche séparée publie ensuite les messages en attente, et les marque envoyés. Si RabbitMQ est
arrêté, le message attend dans la table et part au redémarrage (R-06). Conséquence assumée : un
message peut être publié **deux fois** (publié, puis panne avant d'être marqué envoyé).

**Consommateurs idempotents.** Chaque consommateur enregistre l'`eventId` de chaque message
traité (table `evenement_traite`), dans la même transaction que son effet. Un message déjà vu est
ignoré (R-05). L'outbox (« au moins une fois ») et l'idempotence donnent ensemble l'effet
« exactement une fois ».

**Ordre non garanti.** Chaque consommateur se protège des messages qui arrivent dans le
désordre. Exemple imposé : si `commande.annulee` arrive avant `commande.creee`,
inventory-service retient l'annulation (table `annulation_recue`) et ne réservera rien. Si les deux
messages sont traités exactement en même temps, la réservation peut se faire malgré tout :
order-service reçoit alors `stock.reserve` sur une commande ANNULEE et redemande la libération.

Une commande EN_ATTENTE n'expire jamais : si inventory-service est arrêté, elle attend son
retour (R-07). Le délai de 15 minutes ne court qu'à partir de la demande de paiement.

## Conséquences

- Les règles et les statuts sont à un seul endroit (order-service), donc plus faciles à déboguer.
- Le correlationId de la commande voyage dans chaque message : une commande se suit dans les
  logs des trois services.
- Chaque service ajoute deux tables (`outbox`, `evenement_traite`) et une tâche de publication.
- La cohérence est « à terme » : pendant quelques millisecondes, la commande est EN_ATTENTE alors
  que le stock est déjà réservé.

## Options écartées

- **Chorégraphie** (chaque service réagit aux événements des autres, sans chef d'orchestre) :
  pas de point central, mais les règles sont éparpillées et le cycle de vie difficile à suivre.
- **Publier directement après le commit** : si RabbitMQ est arrêté à ce moment, le message est
  perdu et la commande reste EN_ATTENTE pour toujours.
- **Transaction distribuée (XA, deux phases)** : lourde, mal prise en charge par RabbitMQ, et elle
  couplerait la disponibilité de tous les services.

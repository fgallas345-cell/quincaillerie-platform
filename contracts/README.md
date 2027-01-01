# contracts

Les contrats des événements échangés par RabbitMQ (exchange `commerce.events`). C'est le
**seul** élément partagé entre les services (ADR-0002) : le producteur et les consommateurs de
chaque événement sont testés contre le même schéma.

## Contenu

| Fichier | Rôle |
|---|---|
| `evenements/enveloppe.schema.json` | L'enveloppe commune : `eventId`, `type`, `version`, `occurredAt`, `correlationId`, `data` |
| `evenements/<type>.v1.schema.json` | Le contenu (`data`) de chaque événement, version 1, avec son producteur et ses consommateurs (`x-producteur`, `x-consommateurs`) |
| `evenements/exemples/<type>.v1.json` | Un message valide de chaque type |
| `verifier.test.mjs` | La vérification (voir ci-dessous) |

## Les 10 événements

| Événement | Producteur | Consommateur |
|---|---|---|
| `produit.cree` | catalog-service | inventory-service |
| `commande.creee` | order-service | inventory-service |
| `stock.reserve` | inventory-service | order-service |
| `stock.refuse` | inventory-service | order-service |
| `paiement.demande` | order-service | payment-service |
| `paiement.reussi` | payment-service | order-service |
| `paiement.echoue` | payment-service | order-service |
| `commande.confirmee` | order-service | inventory-service |
| `commande.annulee` | order-service | inventory-service |
| `remboursement.demande` | order-service | payment-service |

## Règles d'évolution

- **Ajouter un champ** : permis sans changer de version. Chaque consommateur ignore les champs
  qu'il ne connaît pas (la vérification le teste).
- **Retirer ou renommer un champ, changer son sens ou son type** : nouvelle version
  (`<type>.v2.schema.json`, `"version": 2`). Le producteur publie les deux versions le temps que
  tous les consommateurs soient passés à la nouvelle.
- La clé de routage RabbitMQ est le nom du type (`commande.creee`).

## Vérifier

```powershell
cd contracts
npm ci
npm test
```

32 tests :

- chaque exemple respecte son schéma ;
- **des exemples faussés sont refusés** (sans identifiant, date sans fuseau, mauvais type,
  version 2, donnée obligatoire absente...) : un schéma qui accepte tout ne protège rien ;
- un champ ajouté est accepté ;
- la topologie RabbitMQ (`infra/rabbitmq/definitions.json`) correspond exactement aux
  producteurs et consommateurs déclarés dans les schémas.

# Plateforme de commande pour quincaillerie

Plateforme en microservices : un client commande et paie en ligne, le gérant suit le stock
et les commandes, le livreur valide ses livraisons. Projet d'apprentissage des microservices.

## Architecture

| Composant | Techno | Rôle |
|---|---|---|
| `services/catalog-service` | NestJS | Produits, catégories, prix |
| `services/order-service` | Spring Boot | Commandes, saga, livraison |
| `services/inventory-service` | Spring Boot | Stock et réservations |
| `services/payment-service` | NestJS | Paiement simulé |
| `gateway` | Spring Cloud Gateway | Entrée unique, contrôle du JWT |
| `apps/boutique-react` | React | Boutique client |
| `apps/backoffice-angular` | Angular | Back-office du gérant |
| `apps/livreur-flutter` | Flutter | App du livreur |

Les services échangent par événements RabbitMQ (exchange `commerce.events`). Un seul appel
direct existe : `order-service` demande les prix à `catalog-service`.

## Prérequis

- Git 2.40+
- Docker Desktop (avec Docker Compose v2)
- Java 25 (Temurin) — Maven n'est pas nécessaire : chaque projet Java a son Maven Wrapper
- Node.js 24 LTS

## Démarrage

### Tout lancer avec Docker (aucun Java nécessaire)

```powershell
Copy-Item .env.example .env   # une seule fois
docker compose --env-file .env -f infra/docker-compose.yml --profile order up -d --build
```

`--build` reconstruit l'image d'order-service si le code a changé. Attendre que
`docker compose --env-file .env -f infra/docker-compose.yml --profile order ps` affiche
les deux conteneurs en `(healthy)`. Logs du service :
`docker compose --env-file .env -f infra/docker-compose.yml --profile order logs -f order-service`.

### Développer un service (base dans Docker, service sur le poste)

```powershell
# 1. Configuration locale (une seule fois), puis adapter les valeurs si besoin
Copy-Item .env.example .env

# 2. Infrastructure : seulement la base de order-service
docker compose --env-file .env -f infra/docker-compose.yml --profile order up -d order-db

# 3. Service
cd services/order-service
.\mvnw.cmd spring-boot:run
```

Vérifier : `Invoke-RestMethod http://localhost:8081/actuator/health/readiness` répond `UP`.

Logs : en JSON par défaut (comme en production). Pour des logs texte lisibles en local :
`.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"`.

Documentation de l'API : http://localhost:8081/swagger-ui.html (description brute :
http://localhost:8081/v3/api-docs).

Annuler une commande avant son paiement (EF-08) : `POST /api/v1/commandes/{id}/annulation`
(le client, avec son `X-Client-Id` ; le gérant, avec `X-Role: GERANT`, provisoire jusqu'au lot 5).
Réponse 409 si la commande est déjà payée ou déjà annulée.

Délai de paiement : 15 minutes après la réservation du stock (`payerAvant` dans le suivi), puis
annulation automatique (R-03). Pour le démontrer sans attendre, et seulement pour cela :
`$env:COMMANDE_DELAI_PAIEMENT = "1m"` avant `docker compose ... up -d order-service`, puis
`Remove-Item Env:COMMANDE_DELAI_PAIEMENT` et relancer.

Chaque réponse porte un en-tête `X-Correlation-Id`, présent aussi dans les logs et dans
chaque erreur : c'est l'identifiant à donner pour retrouver ce qui s'est passé.

Arrêter l'infrastructure : `docker compose --env-file .env -f infra/docker-compose.yml --profile order down`
(les données restent dans le volume ; ajouter `-v` pour les effacer).

| Service | Port | Base (port machine) | Profil Compose |
|---|---|---|---|
| order-service | 8081 | PostgreSQL 18.7 (5433) | `order` |
| catalog-service | 8082 | PostgreSQL 18.7 (5434) | `catalog` |
| inventory-service | 8083 | PostgreSQL 18.7 (5435) | `inventory` |
| payment-service | 8084 | PostgreSQL 18.7 (5436) | `payment` |

### catalog-service dans Docker

```powershell
docker compose --env-file .env -f infra/docker-compose.yml --profile catalog up -d --build
```

Les deux services ensemble : `--profile order --profile catalog`.

Depuis PowerShell 5.1, toujours préciser l'encodage pour un corps JSON accentué :
`-ContentType "application/json; charset=utf-8"`. Sans lui, PowerShell n'envoie pas de
l'UTF-8, et le service refuse la requête (400) plutôt que d'enregistrer un texte abîmé.

### catalog-service (NestJS) en local

```powershell
docker compose --env-file .env -f infra/docker-compose.yml --profile catalog up -d catalog-db
cd services/catalog-service
npm ci               # une fois, après un clone ou un changement de package-lock.json
npm run start:dev    # relance le service à chaque modification
```

Routes (préfixe `/api/v1`) :

| Route | Accès | Rôle |
|---|---|---|
| `GET /categories` | Public | Les 7 catégories de référence |
| `GET /produits?recherche=&categorie=&page=&taille=` | Public | Recherche paginée (20 par page), produits actifs |
| `GET /produits?ids=a,b,c` | Public | Plusieurs produits en un appel, désactivés compris (pour order-service) |
| `GET /produits/{id}` | Public | Un produit |
| `POST /produits` | Gérant | Créer |
| `PATCH /produits/{id}` | Gérant | Modifier ou désactiver ; `version` obligatoire (verrou optimiste) |

En attendant Keycloak (lot 5), le gérant se déclare par l'en-tête provisoire `X-Role: GERANT`.

Créer un produit publie `produit.cree` (outbox, ADR-0008) : inventory-service lui crée aussitôt
une ligne de stock à 0, que le gérant remplit par une réception. Si RabbitMQ est arrêté, le
produit est créé quand même et l'événement part à son retour. En local, lancer aussi le profil
`messagerie` pour que l'événement soit publié.

Documentation de l'API : http://localhost:8082/swagger-ui (JSON : http://localhost:8082/v3/api-docs).
Logs en JSON ECS par défaut ; en texte lisible : `$env:LOG_FORMAT = "texte"; npm run start:dev`.
Erreurs au format Problem Details, avec les mêmes `type` et le même `X-Correlation-Id`
qu'order-service.

Vérifications (les mêmes qu'en CI) : `npm run lint`, `npm run format:check`,
`npm run typecheck`, `npm test`, `npm run test:e2e` (Docker requis), `npm run build`.

### RabbitMQ (messagerie entre services)

```powershell
docker compose --env-file .env -f infra/docker-compose.yml --profile messagerie up -d
```

Interface d'administration : http://localhost:15672 (identifiants `RABBITMQ_USER` et
`RABBITMQ_PASSWORD` de `.env`). La topologie (exchange `commerce.events`, une file par
service, files mortes) est dans `infra/rabbitmq/definitions.json`, importée au démarrage par
le conteneur `rabbitmq-topologie`. Les contrats des événements sont dans `contracts/`
(`npm test` pour les vérifier).

Chaque service a trois files : `<service>.evenements` (ce qu'il traite), `.attente` (un message
en échec passager y attend 10 s avant un nouvel essai, 5 fois au plus, ADR-0010) et `.dlq` (file
morte : message invalide ou échec persistant, à examiner). Après un changement de
`definitions.json`, relancer l'import : `docker compose ... up rabbitmq-topologie` (il ne fait
qu'ajouter ce qui manque).

### inventory-service (stock et réservations)

inventory-service écoute `commande.creee` dans
la file `inventory-service.evenements`, réserve tout le stock de la commande ou rien, et
répond `stock.reserve` ou `stock.refuse` (via son outbox). Ensuite, `commande.confirmee` fait
sortir le stock réservé du magasin et `commande.annulee` le libère.

order-service orchestre la saga (ADR-0008) : il écoute `order-service.evenements` et fait
avancer la commande (EN_ATTENTE → STOCK_RESERVE → CONFIRMEE, ou ANNULEE), en publiant à chaque
fois la demande suivante. Un message rejoué n'est traité
qu'une fois (table `evenement_traite`) ; un message illisible part dans la file morte.

Stock de démonstration (après un premier démarrage, pour que les tables existent) :

```powershell
docker compose --env-file .env -f infra/docker-compose.yml cp infra/donnees-demo/stock.sql inventory-db:/tmp/stock.sql
docker compose --env-file .env -f infra/docker-compose.yml exec inventory-db psql -U inventory_user -d inventory_db -f /tmp/stock.sql
```

API du gérant (EF-10, EF-14), en-têtes provisoires `X-Role: GERANT` et `X-Utilisateur-Id`
jusqu'au lot 5 ; documentation : http://localhost:8083/swagger-ui.html

| Route | Rôle |
|---|---|
| `GET /api/v1/stocks?sousSeuil=true` | le stock, ou seulement les articles sous leur seuil d'alerte |
| `GET /api/v1/stocks/{produitId}` | un article et ses 20 derniers mouvements |
| `POST /api/v1/stocks/{produitId}/mouvements` | ajuster : `{ "variation": 20, "motif": "Réception" }` (jamais sous le réservé : 409) |
| `PATCH /api/v1/stocks/{produitId}` | fixer le seuil : `{ "seuilAlerte": 5 }` |

Chaque changement du stock physique est un mouvement, avec son auteur, sa date et son motif :
les ajustements du gérant, et les ventes (commande confirmée). En PowerShell 5.1, envoyer les
accents avec `-ContentType "application/json; charset=utf-8"`, sinon la requête est refusée (400).

La brouette de démonstration n'a qu'un exemplaire : deux commandes simultanées montrent
qu'une seule obtient la réservation (R-09).

### payment-service (paiement simulé)

payment-service écoute `paiement.demande` et simule l'opérateur Mobile Money : un numéro qui
finit par `00` est refusé (`paiement.echoue`), par `99` reste sans réponse, sinon le paiement
réussit (`paiement.reussi`). Il traite aussi `remboursement.demande` (R-04). Seuls les deux
derniers chiffres du téléphone sont gardés.

Le gérant lit les paiements d'une commande (en-tête `X-Role` provisoire jusqu'au lot 5) :

```powershell
Invoke-RestMethod "http://localhost:8084/api/v1/paiements?commandeId=<id>" -Headers @{ 'X-Role' = 'GERANT' }
```

En local, sans Docker pour le service : `npm ci`, puis `npm run start:dev` (base du profil
`payment` et RabbitMQ du profil `messagerie` démarrés). Tests : `npm test` (unitaires) et
`npm run test:e2e` (PostgreSQL et RabbitMQ réels, par Testcontainers). Documentation de l'API :
http://localhost:8084/swagger-ui.

### Toute la plateforme et la recette R-08

```powershell
docker compose --env-file .env -f infra/docker-compose.yml --profile plateforme up -d --build
.\infra\recette\r08.ps1
```

Le profil `plateforme` démarre tous les services, leurs bases et RabbitMQ. Le script `r08.ps1` rejoue
la recette R-08 du cahier des charges : il charge les produits de démonstration
(`infra/donnees-demo/catalogue.sql`), arrête catalog-service, vérifie qu'order-service répond
503 rapidement sans créer de commande, puis relance le catalogue et vérifie la reprise. Il
affiche OK ou ÉCHEC pour chaque critère (code de sortie 1 en cas d'échec).

Les produits de démonstration ne sont jamais chargés par une migration : ils n'ont rien à
faire en production.

## Organisation du dépôt

```
services/     microservices métier
gateway/      API Gateway
apps/         interfaces (web et mobile)
contracts/    schémas JSON des événements partagés
infra/        Docker Compose, Keycloak, observabilité
docs/adr/     décisions d'architecture
```

## Contribuer

Voir [CONTRIBUTING.md](CONTRIBUTING.md) : branches, format des commits, pull requests.

## Décisions d'architecture

Voir [docs/adr/](docs/adr/).

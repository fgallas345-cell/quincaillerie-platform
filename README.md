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

```powershell
Copy-Item .env.example .env   # puis adapter les valeurs si besoin
docker compose -f infra/docker-compose.yml up -d
```

> L'infrastructure arrive au lot 1. Cette section sera complétée au fur et à mesure.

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

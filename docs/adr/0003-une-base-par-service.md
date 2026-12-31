# ADR-0003 : Une base PostgreSQL par service, schéma géré par Flyway

- **Statut** : accepté
- **Date** : 2026-12-31

## Contexte

Les microservices doivent pouvoir évoluer, être déployés et tomber en panne
indépendamment. Une base partagée crée un couplage caché : un service qui change une
table casse les autres, et une panne de la base les arrête tous.

## Décision

- Chaque service a sa propre instance PostgreSQL, dans son propre conteneur, avec son
  propre utilisateur. Aucun service ne lit la base d'un autre : les données d'un autre
  service s'obtiennent par son API ou par ses événements.
- Le schéma ne change que par des migrations versionnées (Flyway côté Spring), appliquées
  au démarrage. Hibernate est en `ddl-auto: validate` : il vérifie, il ne modifie jamais.
- Une migration fusionnée sur `main` ne se modifie jamais ; une correction est une nouvelle
  migration.
- Les règles métier simples sont aussi des contraintes SQL (statut connu, quantité positive,
  clé d'idempotence unique) : dernière défense si le code a un bug.
- Version figée : `postgres:18.7-alpine`, la même en local et dans les tests (Testcontainers).

## Conséquences

- Pas de jointure entre services : une commande copie le nom et le prix du produit
  (EF-04), au lieu de les lire dans la base du catalogue.
- Pas de transaction entre services : la cohérence passe par la saga et l'outbox (lot 4).
- Quatre bases à faire tourner en local : les profils Docker Compose limitent la charge.

## Options écartées

- **Une base partagée** : simple au début, mais couple tous les services.
- **Une seule instance, un schéma par service** : moins lourd, mais une panne ou une
  surcharge de l'instance touche tous les services. Option raisonnable si la machine est
  trop juste.
- **PostgreSQL 19.0** : version « .0 » sortie récemment ; on attend des correctifs.

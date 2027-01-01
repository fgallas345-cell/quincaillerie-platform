# ADR-0006 : TypeORM pour l'accès aux données des services NestJS

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

catalog-service a besoin d'un outil d'accès à PostgreSQL, avec des migrations (cahier des
charges : « migrations de l'ORM côté NestJS »). État des candidats au 1er janvier 2027 :

| | TypeORM + `@nestjs/typeorm` | Drizzle + `@nestjs/drizzle` | Prisma |
|---|---|---|---|
| Version | 1.1.4 + 12.0.4 | 0.45 + 0.0.2 | CLI 8.0.2, client 7.10.1 |
| Intégration Nest | Officielle, ancienne | Officielle, toute neuve | Non officielle |
| Style | Entités et décorateurs, proche de JPA | SQL écrit en TypeScript | Schéma dans un langage à part |

## Décision

- **TypeORM 1.x**, via `@nestjs/typeorm`.
- Migrations **écrites à la main en SQL** dans des classes TypeORM, listées explicitement, et
  appliquées au démarrage (`migrationsRun`), comme Flyway dans order-service. Chaque migration
  dans sa propre transaction (`migrationsTransactionMode: each`).
- **`synchronize` toujours désactivé.**
- Un test de bout en bout remplace le `ddl-auto: validate` de Hibernate : le constructeur de
  schéma de TypeORM calcule les requêtes nécessaires pour aligner la base sur les entités ;
  le test exige qu'il n'y en ait aucune.
- Contraintes (unicité, vérification, clé étrangère, index) nommées et déclarées **à la fois**
  dans la migration et dans l'entité.
- BIGINT (montants en FCFA) convertis en `number` par un convertisseur qui refuse toute perte
  de précision.

## Conséquences

- Les entités ressemblent aux entités JPA d'order-service ; l'outil le plus répandu dans les
  projets NestJS.
- Le test de schéma a trouvé 10 différences dès son premier lancement : des contraintes
  présentes seulement dans le SQL, que TypeORM aurait supprimées avec `synchronize`. Il a aussi
  été vérifié en sens inverse (une longueur de colonne changée sans migration le fait échouer).
- Les index sur expression (`lower(nom) gin_trgm_ops`) ne sont pas gérés par TypeORM : ils
  vivent seulement dans les migrations, et TypeORM les ignore sans les supprimer.
- Le pilote `pg` renvoie les BIGINT en texte : sans convertisseur, `prix + 100` donnerait
  `"4500100"`.

## Options écartées

- **Drizzle** : proche du SQL et prometteur, mais son intégration Nest en 0.0.2 est trop jeune.
- **Prisma** : CLI et client dans deux versions majeures différentes, signe d'une transition
  en cours ; schéma dans un langage propre à Prisma.
- **Migrations générées automatiquement** (`typeorm migration:generate`) : utile pour un
  brouillon, mais le SQL livré doit être relu et écrit intentionnellement.

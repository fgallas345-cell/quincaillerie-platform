# ADR-0005 : Outillage des services NestJS

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

catalog-service (et plus tard payment-service) est écrit en NestJS. Le cahier des charges
demande les mêmes conventions qu'order-service : lint, tests, build bloquants en CI,
versions figées, sondes de santé, arrêt propre. Le générateur officiel (`@nestjs/cli` 12.1.0)
produit un squelette récent, mais y ajoute des éléments qui ne conviennent pas au projet.

## Décision

- Partir du générateur officiel et garder ses choix récents : modules ES (ESM), TypeScript 6
  strict, Vitest pour les tests, oxlint (lint avec typage) et Prettier (format).
- Retirer :
  - `@nestjs/observe` : agent qui envoie traces et métriques vers un service en ligne tiers
    (observe.nestjs.com). Aucune donnée ne sort vers un tiers sans décision explicite ;
    l'observabilité du projet passe par OpenTelemetry et Grafana (lot 7).
  - `@nestjs/mau` et le script `deploy` : déploiement sur la plateforme d'hébergement de Nest.
  - Les fichiers d'instructions pour assistants IA (`.agents/`, `.claude/skills/`,
    `AGENTS.md`, `CLAUDE.md`) : ils ne font pas partie du service, et un dossier
    `.claude/skills/` serait chargé automatiquement par les assistants qui ouvrent le dépôt.
- Versions exactes dans `package.json` (`.npmrc` : `save-exact=true`), `package-lock.json`
  versionné, installation en CI par `npm ci`. Node 24 LTS imposé (`engines`,
  `engine-strict=true`).
- Lint bloquant : `oxlint --type-aware --deny-warnings` (équivalent de `-Werror` en Java).
  La règle `no-floating-promises` est en erreur : une promesse non attendue est une source
  classique d'erreurs silencieuses.
- Mêmes conventions qu'order-service : port fixe (8082), préfixe `/api/v1`, sondes
  `/actuator/health/liveness` et `/actuator/health/readiness`, arrêt propre sur SIGTERM.

## Conséquences

- Une commande par contrôle, identique en local et en CI : `npm run lint`, `format:check`,
  `typecheck`, `test`, `test:e2e`, `build`.
- Les sondes répondent au format de `@nestjs/terminus` (`{"status":"ok"}`) et non de Spring
  (`{"status":"UP"}`) ; sans importance pour Docker et Kubernetes, qui ne lisent que le code
  HTTP (200 ou 503).
- ESM impose l'extension `.js` dans les imports relatifs (`./app.module.js`), même en
  TypeScript.

## Options écartées

- **Garder `@nestjs/observe`** : dépendance à un service tiers, et données envoyées hors du
  poste avec des clés factices par défaut.
- **Jest et ESLint** (anciens choix par défaut de Nest) : plus lents ; le générateur actuel
  est passé à Vitest et oxlint.

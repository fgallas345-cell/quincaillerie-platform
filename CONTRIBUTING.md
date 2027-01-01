# Contribuer

Ces règles s'appliquent même en travaillant seul : elles gardent un historique lisible
et préparent au travail en équipe.

## 1. Une branche courte par sujet

On ne travaille jamais directement sur `main`. `main` doit toujours être stable.

```powershell
git switch main
git pull                          # quand un dépôt distant existe
git switch -c feat/order-creation # crée la branche et s'y place
```

Nom de branche : `<type>/<sujet-court-en-kebab-case>`.

| Type | Usage |
|---|---|
| `feat/` | Nouvelle fonctionnalité |
| `fix/` | Correction de bug |
| `chore/` | Outillage, configuration, dépendances |
| `docs/` | Documentation seule |
| `refactor/` | Réorganisation du code sans changement de comportement |
| `test/` | Ajout ou correction de tests |
| `ci/` | Pipelines d'intégration continue |

## 2. Commits au format Conventional Commits

Format : `<type>(<portée>): <résumé à l'impératif, en minuscules, sans point final>`

```
feat(order): créer une commande avec Idempotency-Key
fix(inventory): empêcher un stock disponible négatif
docs(adr): ajouter l'ADR sur la saga orchestrée
chore: initialiser le dépôt
```

- **type** : les mêmes que pour les branches (`feat`, `fix`, `chore`, `docs`, `refactor`, `test`, `ci`).
- **portée** (facultative) : le composant touché (`order`, `catalog`, `inventory`, `payment`,
  `gateway`, `infra`, `adr`...).
- Un commit = un changement cohérent. Le corps du message (après une ligne vide) explique
  le **pourquoi** si ce n'est pas évident.
- Changement incompatible : `feat(order)!: ...` et une ligne `BREAKING CHANGE: ...` dans le corps.

## 3. Une pull request par branche

- La PR décrit le quoi, le pourquoi et comment vérifier (voir le modèle).
- La CI doit être verte : lint, tests, build, analyse de vulnérabilités (voir l'ADR-0004).
  Avant de pousser, lancer la même vérification en local :
  `cd services/order-service; .\mvnw.cmd verify`.
- On relit sa propre PR ligne par ligne avant de fusionner.
- Fusion par **squash** : un sujet = un commit propre sur `main`. La branche est ensuite supprimée.

## 4. Base de données

Le schéma ne change que par migration : Flyway côté Spring, migrations de l'ORM côté NestJS.
Une migration déjà fusionnée ne se modifie jamais : on en ajoute une nouvelle.

## 5. Secrets

Aucun secret dans Git. Les valeurs locales vont dans `.env` (ignoré) ; `.env.example`
documente les variables attendues avec des valeurs factices.

## 6. Décisions d'architecture

Toute décision structurante est consignée dans un ADR (`docs/adr/`), à partir de
`docs/adr/0000-modele.md`.

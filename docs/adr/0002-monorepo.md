# ADR-0002 : Un seul dépôt Git pour toute la plateforme

- **Statut** : accepté
- **Date** : 2026-12-31

## Contexte

La plateforme compte 4 services, une gateway, 3 interfaces et des contrats d'événements
partagés. Une seule personne développe, et tout doit démarrer avec une seule commande.

## Décision

Tout le code vit dans le dépôt `quincaillerie-platform` (monorepo), organisé en
`services/`, `gateway/`, `apps/`, `contracts/`, `infra/` et `docs/`. Chaque service reste
autonome : son propre build, ses propres tests, sa propre image Docker. La CI ne construit
que les dossiers modifiés.

## Conséquences

- Un changement de contrat et ses deux côtés (producteur, consommateur) tiennent dans une
  seule pull request.
- Un seul clone pour tout lancer et tout relire.
- Risque : coupler les services par facilité (code partagé entre eux). Règle : aucun service
  n'importe le code d'un autre ; seuls les schémas de `contracts/` sont partagés.

## Options écartées

- **Un dépôt par service** : plus proche de grandes équipes, mais lourd pour une personne
  (versions croisées, plusieurs CI, plusieurs clones).

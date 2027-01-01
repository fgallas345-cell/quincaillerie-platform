# ADR-0004 : Intégration continue dès le lot 1, avec GitHub Actions

- **Statut** : accepté
- **Date** : 2027-01-01

## Contexte

Le cahier des charges exige que la CI bloque la fusion si le lint, les tests, le build ou
l'analyse de vulnérabilités échouent, et 80 % de couverture sur le code métier. Le plan
initial plaçait la CI au lot 7 ; or ces règles s'appliquent dès la première pull request.

## Décision

- Un workflow GitHub Actions par service (`.github/workflows/<service>.yml`), lancé par
  toute pull request, et par un push sur `main` seulement si les fichiers du service changent.
- Job `verifier` : `./mvnw -B verify`, la même commande qu'en local. Elle enchaîne le lint
  du compilateur (`-Xlint:all`, avertissements traités comme des erreurs), les tests sur
  un vrai PostgreSQL (Testcontainers), la couverture JaCoCo (≥ 80 % des lignes de
  `commande.domaine` et `commande.application`) et le build du JAR.
- Job `image` : lint du Dockerfile (hadolint), construction de l'image, analyse Trivy qui
  échoue sur une faille HAUTE ou CRITIQUE ayant un correctif.
- Actions tierces épinglées par empreinte de commit ; droits du jeton limités à la lecture.
- Dependabot propose chaque semaine les mises à jour (Maven, images Docker, actions).
- `main` est protégée : fusion uniquement par pull request, avec les deux jobs au vert.

## Conséquences

- Aucun changement ne peut casser `main` sans que la CI le signale.
- L'image de base est corrigée à la construction (`apk upgrade`) : des failles publiées
  après l'image Temurin ont été trouvées par Trivy dès la première analyse.
- Un nouveau paquet vulnérable sans correctif ne bloque pas (`ignore-unfixed`) : on ne
  pourrait rien y faire ; il apparaîtra dès qu'un correctif existera.
- Pas de filtre par chemin sur les pull requests : les jobs sont obligatoires pour
  fusionner, et un job filtré ne se lancerait jamais sur une PR qui ne touche que la
  documentation, qui resterait alors bloquée. Coût : environ 5 minutes de CI par PR,
  gratuites sur un dépôt public. À revoir au lot 2, avec un deuxième service : un workflow
  unique qui détecte les dossiers modifiés et publie toujours un statut.

## Options écartées

- **CI au lot 7 seulement** : les lots 1 à 6 seraient développés sans filet.
- **Étiquettes d'actions (`@v7`)** : plus lisibles, mais déplaçables par un tiers.
- **Publication de l'image dans un registre** : inutile tant qu'aucun environnement ne la
  déploie ; prévu avec Kubernetes au lot 7.

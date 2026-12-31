# ADR-0001 : Consigner les décisions d'architecture par ADR

- **Statut** : accepté
- **Date** : 2026-12-31

## Contexte

Le projet fait des choix structurants (découpage en services, messagerie, sécurité).
Dans six mois, personne ne se souviendra pourquoi. Le cahier des charges exige que chaque
choix puisse être expliqué sans notes.

## Décision

Chaque décision structurante est écrite dans un fichier `docs/adr/NNNN-titre.md`,
d'une page au plus, à partir du modèle `0000-modele.md`. Un ADR accepté ne se réécrit pas :
s'il change, un nouvel ADR le remplace et l'ancien passe au statut « remplacé ».

## Conséquences

- L'historique des décisions vit avec le code et passe par les mêmes pull requests.
- Écrire un ADR oblige à formuler le contexte et les options écartées.
- Coût : quelques minutes par décision.

## Options écartées

- **Wiki séparé** : se désynchronise du code, n'est pas relu en pull request.
- **Rien d'écrit** : les décisions se perdent et se rediscutent.

import type { ValidationError } from 'class-validator';
import { ErreurChamp, ErreurMetier } from './erreur-metier.js';

/**
 * Transforme les erreurs de class-validator (un arbre : un objet, ses propriétés, leurs
 * sous-objets...) en une liste plate `{ champ, message }`, triée, avec le même format de
 * chemin qu'order-service : `lignes[0].quantite`.
 */
export function aplatirErreurs(
  erreurs: ValidationError[],
  parent = '',
): ErreurChamp[] {
  const resultat: ErreurChamp[] = [];
  for (const erreur of erreurs) {
    const champ = /^\d+$/.test(erreur.property)
      ? `${parent}[${erreur.property}]`
      : parent
        ? `${parent}.${erreur.property}`
        : erreur.property;
    for (const message of Object.values(erreur.constraints ?? {})) {
      resultat.push({ champ, message });
    }
    resultat.push(...aplatirErreurs(erreur.children ?? [], champ));
  }
  return resultat.sort(
    (a, b) =>
      a.champ.localeCompare(b.champ) || a.message.localeCompare(b.message),
  );
}

/** Utilisé par le ValidationPipe global à la place de son erreur par défaut. */
export function erreurDeValidation(erreurs: ValidationError[]): ErreurMetier {
  return ErreurMetier.donneesInvalides(
    'La requête contient des données invalides.',
    aplatirErreurs(erreurs),
  );
}

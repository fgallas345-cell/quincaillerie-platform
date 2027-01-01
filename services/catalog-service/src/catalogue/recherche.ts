/**
 * Prépare un mot cherché pour un `LIKE` SQL : « 50% » doit chercher le texte « 50% »,
 * et non « 50 suivi de n'importe quoi ». Dans un LIKE, `%` veut dire « n'importe quelle
 * suite de caractères » et `_` « n'importe quel caractère » ; on les neutralise avec `\`.
 *
 * Le résultat est en minuscules et entouré de `%` : il correspond à l'index
 * `ix_produit_nom_trgm`, construit sur `lower(nom)`.
 */
export function motifRecherche(mot: string): string {
  const echappe = mot
    .trim()
    .toLowerCase()
    .replace(/[\\%_]/g, (caractere) => `\\${caractere}`);
  return `%${echappe}%`;
}

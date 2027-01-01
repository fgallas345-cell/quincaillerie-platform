import { ValueTransformer } from 'typeorm';

/**
 * Convertit une colonne BIGINT (montant en FCFA) en nombre JavaScript, et inversement.
 *
 * Pourquoi : le pilote PostgreSQL renvoie les BIGINT sous forme de texte ("4500"), car un
 * BIGINT peut dépasser le plus grand entier exact de JavaScript (2^53 - 1, environ
 * 9 millions de milliards). Sans ce convertisseur, `montant + 100` donnerait "4500100".
 * Un montant en FCFA n'approche jamais cette limite ; si c'était le cas, on refuse
 * plutôt que d'arrondir en silence.
 */
export const entierFcfa: ValueTransformer = {
  to(valeur: number | null | undefined): number | null | undefined {
    return valeur;
  },
  from(valeur: string | null): number | null {
    if (valeur === null) {
      return null;
    }
    const nombre = Number(valeur);
    if (!Number.isSafeInteger(nombre)) {
      throw new Error(
        `Montant hors des entiers exacts de JavaScript : ${valeur}`,
      );
    }
    return nombre;
  },
};

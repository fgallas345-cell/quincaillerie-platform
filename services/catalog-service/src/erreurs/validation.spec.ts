import type { ValidationError } from 'class-validator';
import { aplatirErreurs } from './validation.js';

const erreur = (
  property: string,
  constraints?: Record<string, string>,
  children: ValidationError[] = [],
): ValidationError => ({ property, constraints, children });

describe('aplatirErreurs', () => {
  it('donne une ligne par contrainte, triée par champ', () => {
    const resultat = aplatirErreurs([
      erreur('prix', { min: 'prix must not be less than 0' }),
      erreur('nom', { isNotEmpty: 'nom should not be empty' }),
    ]);
    expect(resultat.map((e) => e.champ)).toEqual(['nom', 'prix']);
  });

  it('écrit les chemins imbriqués comme order-service : lignes[0].quantite', () => {
    const resultat = aplatirErreurs([
      erreur('lignes', undefined, [
        erreur('0', undefined, [erreur('quantite', { min: 'trop petit' })]),
      ]),
    ]);
    expect(resultat).toEqual([
      { champ: 'lignes[0].quantite', message: 'trop petit' },
    ]);
  });
});

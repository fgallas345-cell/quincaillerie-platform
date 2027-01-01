import { entierFcfa } from './entier-fcfa.transformer.js';

describe('entierFcfa', () => {
  it('convertit le texte renvoyé par PostgreSQL en nombre', () => {
    expect(entierFcfa.from('4500')).toBe(4500);
  });

  it('laisse passer null (colonne vide)', () => {
    expect(entierFcfa.from(null)).toBeNull();
  });

  it('envoie le nombre tel quel à la base', () => {
    expect(entierFcfa.to(35_000)).toBe(35_000);
  });

  it('refuse un montant qui perdrait sa précision en JavaScript', () => {
    // 2^53 + 1 : JavaScript ne sait pas représenter ce nombre exactement.
    expect(() => entierFcfa.from('9007199254740993')).toThrow(/entiers exacts/);
  });
});

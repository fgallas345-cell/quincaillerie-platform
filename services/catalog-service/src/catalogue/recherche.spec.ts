import { motifRecherche } from './recherche.js';

describe('motifRecherche', () => {
  it('met en minuscules, retire les espaces autour et entoure de %', () => {
    expect(motifRecherche('  Marteau ')).toBe('%marteau%');
  });

  it('neutralise les jokers du LIKE', () => {
    expect(motifRecherche('50%')).toBe('%50\\%%');
    expect(motifRecherche('vis_4')).toBe('%vis\\_4%');
  });

  it('neutralise aussi le caractère d’échappement lui-même', () => {
    expect(motifRecherche('a\\b')).toBe('%a\\\\b%');
  });
});

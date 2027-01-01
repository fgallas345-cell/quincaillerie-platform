import {
  MOTIF_REFUS,
  masquerTelephone,
  simulerOperateur,
} from './simulation.js';

describe('simulerOperateur', () => {
  it.each(['770000001', '+221770000012', '770000090'])(
    'réussit pour %s',
    (telephone) => {
      expect(simulerOperateur(telephone)).toEqual({ issue: 'REUSSI' });
    },
  );

  it.each(['770000000', '+221770000100'])(
    'refuse %s (finit par 00)',
    (telephone) => {
      expect(simulerOperateur(telephone)).toEqual({
        issue: 'ECHOUE',
        motif: MOTIF_REFUS,
      });
    },
  );

  it.each(['770000099', '+221770000199'])(
    'ne répond pas pour %s (finit par 99)',
    (telephone) => {
      expect(simulerOperateur(telephone)).toEqual({ issue: 'SANS_REPONSE' });
    },
  );
});

describe('masquerTelephone', () => {
  it('ne garde que les deux derniers chiffres', () => {
    expect(masquerTelephone('770000001')).toBe('*******01');
    expect(masquerTelephone('+221770000012')).toBe('***********12');
  });

  it('ne casse pas sur un numéro très court', () => {
    expect(masquerTelephone('7')).toBe('7');
  });
});

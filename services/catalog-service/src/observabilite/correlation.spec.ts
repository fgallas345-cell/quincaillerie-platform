import { choisirCorrelationId } from './correlation.js';

describe('choisirCorrelationId', () => {
  it('garde un identifiant bien formé', () => {
    expect(choisirCorrelationId('appel-gateway-1234')).toBe(
      'appel-gateway-1234',
    );
  });

  it.each([
    ['absent', undefined],
    ['trop court', 'abc'],
    ['trop long', 'a'.repeat(65)],
    ['avec un retour à la ligne', 'abcdefgh\n{"faux":"log"}'],
    ['en double (tableau)', ['abcdefgh', 'ijklmnop']],
  ])('en crée un nouveau s’il est %s', (_cas, recu) => {
    expect(choisirCorrelationId(recu)).toMatch(/^[0-9a-f-]{36}$/);
  });
});

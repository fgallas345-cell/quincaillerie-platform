import { lirePort, PORT_PAR_DEFAUT } from './port.js';

// Tests unitaires : une fonction, aucune application Nest, exécution en millisecondes.
describe('lirePort', () => {
  it('utilise 8082 quand PORT est absent', () => {
    expect(lirePort({})).toBe(PORT_PAR_DEFAUT);
    expect(PORT_PAR_DEFAUT).toBe(8082);
  });

  it('utilise 8082 quand PORT est vide', () => {
    expect(lirePort({ PORT: '' })).toBe(8082);
  });

  it('lit un port valide', () => {
    expect(lirePort({ PORT: '9000' })).toBe(9000);
  });

  it.each(['abc', '8082abc', '0', '65536', '-1', '80.5'])(
    'refuse « %s »',
    (valeur) => {
      expect(() => lirePort({ PORT: valeur })).toThrow(/PORT invalide/);
    },
  );
});

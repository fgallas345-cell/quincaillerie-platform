import { lireConfigBaseDeDonnees } from './base-de-donnees.js';

describe('lireConfigBaseDeDonnees', () => {
  it('utilise les valeurs de .env.example par défaut', () => {
    expect(lireConfigBaseDeDonnees({})).toEqual({
      hote: 'localhost',
      port: 5434,
      nom: 'catalog_db',
      utilisateur: 'catalog_user',
      motDePasse: 'change-me',
    });
  });

  it("lit les valeurs de l'environnement", () => {
    const config = lireConfigBaseDeDonnees({
      CATALOG_DB_HOST: 'catalog-db',
      CATALOG_DB_PORT: '5432',
      CATALOG_DB_NAME: 'autre_db',
      CATALOG_DB_USER: 'autre_user',
      CATALOG_DB_PASSWORD: 'secret-de-test',
    });

    expect(config).toEqual({
      hote: 'catalog-db',
      port: 5432,
      nom: 'autre_db',
      utilisateur: 'autre_user',
      motDePasse: 'secret-de-test',
    });
  });

  it('refuse un port invalide avec le nom de la variable', () => {
    expect(() => lireConfigBaseDeDonnees({ CATALOG_DB_PORT: 'x' })).toThrow(
      /CATALOG_DB_PORT invalide/,
    );
  });
});

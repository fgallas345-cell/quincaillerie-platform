import { MigrationInterface, QueryRunner } from 'typeorm';

/**
 * Migration 2 : les catégories de référence de la quincaillerie.
 *
 * Des données dans une migration ? Oui pour des données de RÉFÉRENCE, qui font partie du
 * fonctionnement de l'application (le cahier des charges ne prévoit aucune route pour
 * créer une catégorie) et doivent être identiques partout. Non pour des données de test
 * ou de démonstration (produits fictifs), qui n'ont rien à faire en production.
 *
 * Identifiants fixes : une catégorie a le même identifiant sur tous les environnements.
 */
export class AjouterCategories1798765200000 implements MigrationInterface {
  name = 'AjouterCategories1798765200000';

  async up(requete: QueryRunner): Promise<void> {
    await requete.query(`
      INSERT INTO categorie (id, code, nom) VALUES
        ('10000000-0000-0000-0000-000000000001', 'outillage',     'Outillage'),
        ('10000000-0000-0000-0000-000000000002', 'quincaillerie', 'Quincaillerie et visserie'),
        ('10000000-0000-0000-0000-000000000003', 'plomberie',     'Plomberie'),
        ('10000000-0000-0000-0000-000000000004', 'electricite',   'Électricité'),
        ('10000000-0000-0000-0000-000000000005', 'peinture',      'Peinture'),
        ('10000000-0000-0000-0000-000000000006', 'maconnerie',    'Maçonnerie'),
        ('10000000-0000-0000-0000-000000000007', 'jardin',        'Jardin')`);
  }

  async down(requete: QueryRunner): Promise<void> {
    await requete.query(
      `DELETE FROM categorie WHERE id::text LIKE '10000000-0000-0000-0000-00000000000_'`,
    );
  }
}

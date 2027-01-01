-- Produits de DÉMONSTRATION pour catalog-service (données fictives).
--
-- Chargés à la demande (infra/recette/r08.ps1, ou à la main), JAMAIS par une migration :
-- une migration s'applique aussi en production, où ces produits n'ont rien à faire.
--
-- Rejouable sans risque : ON CONFLICT DO NOTHING ne touche pas un produit déjà présent.
-- Identifiants fixes (préfixe 30000000-) : les scripts et les essais à la main les connaissent.
--
-- Chargement à la main, depuis la racine du dépôt :
--   docker compose --env-file .env -f infra/docker-compose.yml cp infra/donnees-demo/catalogue.sql catalog-db:/tmp/catalogue.sql
--   docker compose --env-file .env -f infra/docker-compose.yml exec catalog-db psql -U catalog_user -d catalog_db -f /tmp/catalogue.sql

INSERT INTO produit (id, reference, nom, description, prix, categorie_id, actif, version) VALUES
  ('30000000-0000-4000-8000-000000000001', 'DEMO-MRT-500', 'Marteau de charpentier 500 g',
   'Manche en bois de frêne', 4500, '10000000-0000-0000-0000-000000000001', true, 1),
  ('30000000-0000-4000-8000-000000000002', 'DEMO-TRV-006', 'Jeu de 6 tournevis',
   'Plats et cruciformes', 6000, '10000000-0000-0000-0000-000000000001', true, 1),
  ('30000000-0000-4000-8000-000000000003', 'DEMO-CIM-050', 'Sac de ciment 50 kg',
   'Ciment gris CEM II', 5500, '10000000-0000-0000-0000-000000000006', true, 1),
  ('30000000-0000-4000-8000-000000000004', 'DEMO-BRT-090', 'Brouette 90 L',
   'Cuve en acier galvanisé', 35000, '10000000-0000-0000-0000-000000000006', true, 1),
  ('30000000-0000-4000-8000-000000000005', 'DEMO-VIS-100', 'Boîte de 100 vis à bois 4x40',
   NULL, 1500, '10000000-0000-0000-0000-000000000002', true, 1),
  ('30000000-0000-4000-8000-000000000006', 'DEMO-ROB-012', 'Robinet d''arrêt 1/2 pouce',
   NULL, 3800, '10000000-0000-0000-0000-000000000003', true, 1),
  ('30000000-0000-4000-8000-000000000007', 'DEMO-PNT-025', 'Peinture acrylique blanche 2,5 L',
   'Mat, intérieur', 9500, '10000000-0000-0000-0000-000000000005', true, 1),
  -- Désactivé par le gérant : plus commandable (EF-02).
  ('30000000-0000-4000-8000-000000000008', 'DEMO-PRC-600', 'Perceuse 600 W (retirée)',
   NULL, 25000, '10000000-0000-0000-0000-000000000001', false, 1)
-- Sans cible : ignore tout conflit d'unicité (identifiant OU référence déjà présents).
ON CONFLICT DO NOTHING;

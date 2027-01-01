-- Stock de DÉMONSTRATION pour inventory-service (données fictives), pour les produits de
-- infra/donnees-demo/catalogue.sql. Chargé à la demande, jamais par une migration.
-- Rejouable : ON CONFLICT DO NOTHING ne touche pas un article déjà présent.
--
-- Chargement, depuis la racine du dépôt (inventory-service doit avoir démarré une fois,
-- pour que ses migrations aient créé les tables) :
--   docker compose --env-file .env -f infra/docker-compose.yml cp infra/donnees-demo/stock.sql inventory-db:/tmp/stock.sql
--   docker compose --env-file .env -f infra/docker-compose.yml exec inventory-db psql -U inventory_user -d inventory_db -f /tmp/stock.sql

INSERT INTO article_stock (produit_id, quantite_physique, quantite_reservee, modifie_le, version) VALUES
  ('30000000-0000-4000-8000-000000000001', 50, 0, now(), 0),   -- Marteau
  ('30000000-0000-4000-8000-000000000002', 30, 0, now(), 0),   -- Jeu de 6 tournevis
  ('30000000-0000-4000-8000-000000000003', 200, 0, now(), 0),  -- Sac de ciment 50 kg
  -- Un seul exemplaire : pour rejouer R-09 (deux clients sur le dernier article).
  ('30000000-0000-4000-8000-000000000004', 1, 0, now(), 0),    -- Brouette 90 L
  ('30000000-0000-4000-8000-000000000005', 100, 0, now(), 0),  -- Vis à bois
  ('30000000-0000-4000-8000-000000000006', 12, 0, now(), 0),   -- Robinet d'arrêt
  ('30000000-0000-4000-8000-000000000007', 8, 0, now(), 0),    -- Peinture blanche
  ('30000000-0000-4000-8000-000000000008', 0, 0, now(), 0)     -- Perceuse (retirée)
ON CONFLICT DO NOTHING;

-- Seuils d'alerte de démonstration (EF-14). Seulement là où aucun seuil n'est fixé (0) :
-- rejouer ce fichier n'écrase jamais un seuil choisi par le gérant.
UPDATE article_stock SET seuil_alerte = v.seuil
FROM (VALUES
  ('30000000-0000-4000-8000-000000000001'::uuid, 10),  -- Marteau
  ('30000000-0000-4000-8000-000000000003'::uuid, 40),  -- Ciment
  ('30000000-0000-4000-8000-000000000004'::uuid, 2),   -- Brouette
  ('30000000-0000-4000-8000-000000000006'::uuid, 5),   -- Robinet d'arrêt
  ('30000000-0000-4000-8000-000000000007'::uuid, 5)    -- Peinture
) AS v(produit_id, seuil)
WHERE article_stock.produit_id = v.produit_id AND article_stock.seuil_alerte = 0;

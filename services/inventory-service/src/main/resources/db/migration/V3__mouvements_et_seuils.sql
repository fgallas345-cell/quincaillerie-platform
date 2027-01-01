-- V3 : les mouvements de stock (EF-10) et le seuil d'alerte (EF-14).

-- Seuil d'alerte : un article dont le disponible passe SOUS ce nombre apparaît dans le
-- back-office. 0 par défaut : aucune alerte tant que le gérant n'a pas fixé de seuil.
ALTER TABLE article_stock ADD COLUMN seuil_alerte INTEGER NOT NULL DEFAULT 0;
ALTER TABLE article_stock ADD CONSTRAINT ck_article_seuil_positif CHECK (seuil_alerte >= 0);

-- Chaque changement du stock PHYSIQUE, avec son auteur, sa date et son motif (EF-10). Une ligne
-- n'est jamais modifiée ni supprimée : c'est l'historique qui explique chaque chiffre.
CREATE TABLE mouvement_stock (
    id              UUID          PRIMARY KEY,
    produit_id      UUID          NOT NULL,
    -- AJUSTEMENT : par le gérant (réception, casse, inventaire) ; VENTE : commande confirmée.
    type            VARCHAR(20)   NOT NULL,
    -- Variation signée : +20 pour une réception, -3 pour de la casse.
    variation       INTEGER       NOT NULL,
    -- Le stock physique juste après : l'historique se lit sans recalcul.
    physique_apres  INTEGER       NOT NULL,
    motif           VARCHAR(255)  NOT NULL,
    -- Qui : l'identifiant du gérant, ou « inventory-service » pour une vente.
    auteur          VARCHAR(64)   NOT NULL,
    -- La commande concernée, pour une vente.
    commande_id     UUID,
    survenu_le      TIMESTAMPTZ   NOT NULL,

    CONSTRAINT fk_mouvement_article FOREIGN KEY (produit_id) REFERENCES article_stock (produit_id),
    CONSTRAINT ck_mouvement_type CHECK (type IN ('AJUSTEMENT', 'VENTE')),
    CONSTRAINT ck_mouvement_variation_non_nulle CHECK (variation <> 0),
    CONSTRAINT ck_mouvement_motif_non_vide CHECK (length(trim(motif)) > 0)
);

-- L'historique d'un article, les plus récents d'abord.
CREATE INDEX ix_mouvement_produit_survenu_le ON mouvement_stock (produit_id, survenu_le DESC);

-- V1 : tables de base d'une commande.
-- Règles du cahier des charges : identifiants UUID, montants en FCFA entiers,
-- dates en UTC (timestamptz). Une migration fusionnée ne se modifie jamais.

CREATE TABLE commande (
    id               UUID         PRIMARY KEY,
    -- Identifiant du client dans Keycloak (claim « sub » du JWT, lot 5).
    client_id        VARCHAR(64)  NOT NULL,
    statut           VARCHAR(20)  NOT NULL,
    -- Numéro Mobile Money utilisé pour le paiement simulé (ADR paiement automatique).
    telephone        VARCHAR(20)  NOT NULL,
    -- Somme des lignes, en FCFA. BIGINT : pas de virgule, pas d'arrondi.
    montant_total    BIGINT       NOT NULL,
    -- Clé envoyée par le client dans l'en-tête Idempotency-Key.
    idempotency_key  VARCHAR(64)  NOT NULL,
    cree_le          TIMESTAMPTZ  NOT NULL,
    modifie_le       TIMESTAMPTZ  NOT NULL,
    -- Verrou optimiste : JPA incrémente cette colonne à chaque mise à jour.
    version          BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT ck_commande_statut CHECK (statut IN (
        'EN_ATTENTE', 'STOCK_RESERVE', 'CONFIRMEE', 'EN_PREPARATION',
        'PRETE', 'EN_LIVRAISON', 'LIVREE', 'ANNULEE')),
    CONSTRAINT ck_commande_montant_positif CHECK (montant_total >= 0),
    -- Un double clic avec la même clé ne crée qu'une commande, par client.
    CONSTRAINT uk_commande_client_idempotency UNIQUE (client_id, idempotency_key)
);

-- « Mes commandes » : recherche par client, les plus récentes d'abord.
CREATE INDEX ix_commande_client_cree_le ON commande (client_id, cree_le DESC);

CREATE TABLE ligne_commande (
    id              UUID          PRIMARY KEY,
    commande_id     UUID          NOT NULL REFERENCES commande (id) ON DELETE CASCADE,
    produit_id      UUID          NOT NULL,
    -- Nom et prix copiés depuis le catalogue au moment de la commande (EF-04) :
    -- un changement de prix ultérieur ne modifie pas une commande passée.
    nom_produit     VARCHAR(200)  NOT NULL,
    prix_unitaire   BIGINT        NOT NULL,
    quantite        INTEGER       NOT NULL,

    CONSTRAINT ck_ligne_prix_positif CHECK (prix_unitaire >= 0),
    CONSTRAINT ck_ligne_quantite_positive CHECK (quantite > 0),
    -- Un produit n'apparaît qu'une fois par commande : on augmente la quantité.
    CONSTRAINT uk_ligne_commande_produit UNIQUE (commande_id, produit_id)
);

CREATE TABLE historique_statut (
    id           UUID          PRIMARY KEY,
    commande_id  UUID          NOT NULL REFERENCES commande (id) ON DELETE CASCADE,
    statut       VARCHAR(20)   NOT NULL,
    -- Raison du changement, surtout pour une annulation (« stock insuffisant »...).
    motif        VARCHAR(255),
    survenu_le   TIMESTAMPTZ   NOT NULL
);

-- Historique daté d'une commande, dans l'ordre (EF-07).
CREATE INDEX ix_historique_commande_survenu_le ON historique_statut (commande_id, survenu_le);

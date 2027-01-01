-- V1 : le stock, les réservations, l'idempotence et l'outbox d'inventory-service.

-- Le stock d'un produit. Cahier des charges : disponible = physique − réservé, jamais négatif.
CREATE TABLE article_stock (
    produit_id          UUID          PRIMARY KEY,
    -- Ce qui est réellement en rayon.
    quantite_physique   INTEGER       NOT NULL,
    -- Ce qui est promis à des commandes pas encore payées ou livrées.
    quantite_reservee   INTEGER       NOT NULL DEFAULT 0,
    modifie_le          TIMESTAMPTZ   NOT NULL,
    -- Verrou optimiste : deux réservations simultanées sur le même article ne peuvent pas
    -- réussir toutes les deux (R-09, le dernier article).
    version             BIGINT        NOT NULL,

    CONSTRAINT ck_article_physique_positif CHECK (quantite_physique >= 0),
    CONSTRAINT ck_article_reservee_positive CHECK (quantite_reservee >= 0),
    -- La règle du cahier des charges, garantie par la base elle-même : même si le code avait
    -- un bug, on ne pourrait pas réserver plus que le stock physique.
    CONSTRAINT ck_article_disponible_positif CHECK (quantite_reservee <= quantite_physique)
);

-- Une réservation : tout le stock d'une commande, ou rien (EF-05).
CREATE TABLE reservation (
    id            UUID          PRIMARY KEY,
    -- Une seule réservation par commande, même si commande.creee arrivait deux fois avec des
    -- eventId différents : dernière défense après l'idempotence.
    commande_id   UUID          NOT NULL,
    statut        VARCHAR(20)   NOT NULL,
    cree_le       TIMESTAMPTZ   NOT NULL,
    modifie_le    TIMESTAMPTZ   NOT NULL,

    CONSTRAINT uk_reservation_commande UNIQUE (commande_id),
    -- ACTIVE : stock réservé. CONFIRMEE : commande payée, sortie de stock définitive.
    -- LIBEREE : commande annulée, stock rendu disponible (étapes 4.4 et 4.5).
    CONSTRAINT ck_reservation_statut CHECK (statut IN ('ACTIVE', 'CONFIRMEE', 'LIBEREE'))
);

CREATE TABLE ligne_reservation (
    reservation_id  UUID      NOT NULL REFERENCES reservation (id) ON DELETE CASCADE,
    produit_id      UUID      NOT NULL,
    quantite        INTEGER   NOT NULL,

    CONSTRAINT pk_ligne_reservation PRIMARY KEY (reservation_id, produit_id),
    CONSTRAINT ck_ligne_reservation_quantite CHECK (quantite > 0)
);

-- Idempotence (ADR-0008, R-05) : l'eventId de chaque message traité, enregistré dans la MÊME
-- transaction que son effet. Un message déjà vu est ignoré.
CREATE TABLE evenement_traite (
    event_id    UUID          PRIMARY KEY,
    type        VARCHAR(64)   NOT NULL,
    traite_le   TIMESTAMPTZ   NOT NULL
);

-- L'outbox (ADR-0008), même structure que celle d'order-service.
CREATE TABLE outbox (
    id               UUID          PRIMARY KEY,
    numero           BIGINT        GENERATED ALWAYS AS IDENTITY,
    type             VARCHAR(64)   NOT NULL,
    contenu          JSONB         NOT NULL,
    cree_le          TIMESTAMPTZ   NOT NULL,
    publie_le        TIMESTAMPTZ,
    tentatives       INTEGER       NOT NULL DEFAULT 0,
    derniere_erreur  VARCHAR(500),

    CONSTRAINT uk_outbox_numero UNIQUE (numero)
);

CREATE INDEX ix_outbox_en_attente ON outbox (numero) WHERE publie_le IS NULL;

-- V3 : l'outbox (ADR-0008).
--
-- Un événement n'est jamais envoyé à RabbitMQ pendant la transaction qui écrit la donnée : il
-- est écrit ICI, dans la même transaction. Soit la commande ET son événement sont enregistrés,
-- soit aucun des deux. Une tâche séparée (RelaisOutbox) publie ensuite les lignes en attente.
-- Si RabbitMQ est arrêté, la ligne attend et part au redémarrage (R-06).

CREATE TABLE outbox (
    id               UUID          PRIMARY KEY,
    -- Ordre d'écriture, strictement croissant : les événements partent dans cet ordre.
    -- (cree_le ne suffit pas : deux lignes peuvent avoir la même date à la microseconde.)
    numero           BIGINT        GENERATED ALWAYS AS IDENTITY,
    -- Nom de l'événement = clé de routage RabbitMQ (« commande.creee »).
    type             VARCHAR(64)   NOT NULL,
    -- Le message complet (enveloppe du contrat), tel qu'il sera publié.
    contenu          JSONB         NOT NULL,
    cree_le          TIMESTAMPTZ   NOT NULL,
    -- NULL tant que RabbitMQ n'a pas accusé réception.
    publie_le        TIMESTAMPTZ,
    -- Nombre d'échecs de publication, et la dernière cause : visibles pendant une panne.
    tentatives       INTEGER       NOT NULL DEFAULT 0,
    derniere_erreur  VARCHAR(500),

    CONSTRAINT uk_outbox_numero UNIQUE (numero)
);

-- La requête du relais : « les messages non publiés, dans l'ordre ». Index partiel : il ne
-- contient que les lignes en attente, il reste minuscule même avec des millions de lignes
-- publiées.
CREATE INDEX ix_outbox_en_attente ON outbox (numero) WHERE publie_le IS NULL;

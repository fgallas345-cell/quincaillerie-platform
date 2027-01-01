-- V4 : la saga (ADR-0008). La commande garde les identifiants renvoyés par les autres services,
-- et order-service devient consommateur d'événements, donc idempotent.

-- Renvoyé par inventory-service dans stock.reserve. NULL tant que le stock n'est pas réservé.
ALTER TABLE commande ADD COLUMN reservation_id UUID;
-- Renvoyé par payment-service dans paiement.reussi : c'est ce paiement qu'on rembourserait.
ALTER TABLE commande ADD COLUMN paiement_id UUID;

-- Un eventId par message déjà traité (R-05 : le même message livré deux fois n'a aucun effet
-- la deuxième fois). Écrit dans la même transaction que l'effet du message.
CREATE TABLE evenement_traite (
    event_id    UUID          PRIMARY KEY,
    type        VARCHAR(64)   NOT NULL,
    traite_le   TIMESTAMPTZ   NOT NULL
);

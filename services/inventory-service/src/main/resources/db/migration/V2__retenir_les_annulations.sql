-- V2 : les annulations reçues (ADR-0008, ordre non garanti).
--
-- Le client peut annuler une commande avant que le stock ait répondu. Rien ne garantit alors
-- que commande.annulee arrive APRÈS commande.creee. Chaque annulation reçue est retenue ici :
-- un commande.creee qui arrive ensuite ne réserve rien.
CREATE TABLE annulation_recue (
    commande_id  UUID          PRIMARY KEY,
    motif        VARCHAR(255)  NOT NULL,
    recue_le     TIMESTAMPTZ   NOT NULL
);

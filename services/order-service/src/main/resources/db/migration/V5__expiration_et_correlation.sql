-- V5 : le délai de paiement (EF-09, R-03) et le correlationId de la commande.

-- Échéance du paiement : fixée quand le paiement est demandé (STOCK_RESERVE + 15 min). Une
-- commande EN_ATTENTE n'en a pas : si inventory-service est arrêté, elle attend son retour (R-07).
ALTER TABLE commande ADD COLUMN expire_le TIMESTAMPTZ;

-- L'identifiant qui relie les logs et les messages de cette commande dans tous les services.
-- Gardé pour les actions qui ne viennent ni d'une requête ni d'un message (expiration planifiée).
-- NULL pour les commandes créées avant cette migration.
ALTER TABLE commande ADD COLUMN correlation_id VARCHAR(64);

-- La requête de la tâche d'expiration, chaque minute : « les commandes en attente de paiement
-- dont l'échéance est passée ». Index partiel : seulement les commandes STOCK_RESERVE, il reste
-- minuscule quel que soit l'historique.
CREATE INDEX ix_commande_expiration ON commande (expire_le) WHERE statut = 'STOCK_RESERVE';

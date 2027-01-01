-- V2 : empreinte de la requête qui a créé la commande.
--
-- Sert à l'Idempotency-Key : même clé + même empreinte = renvoi de la commande existante ;
-- même clé + empreinte différente = erreur 409 (la clé a été réutilisée pour autre chose).
-- Empreinte = SHA-256 en hexadécimal, donc toujours 64 caractères.
--
-- On ajoute une V2 au lieu de modifier la V1 : la V1 est déjà appliquée sur des bases
-- (la tienne, celles des tests). Flyway refuserait de démarrer si son contenu changeait.
--
-- NOT NULL directement est possible ici car aucune API n'a encore écrit de commande :
-- la table est vide partout. Sur une table remplie, on procéderait en trois temps :
-- ajouter la colonne nullable, remplir les lignes existantes, puis poser NOT NULL.

ALTER TABLE commande
    ADD COLUMN empreinte_requete VARCHAR(64) NOT NULL;

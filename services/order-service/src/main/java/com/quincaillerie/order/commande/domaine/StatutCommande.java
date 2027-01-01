package com.quincaillerie.order.commande.domaine;

/**
 * Statuts d'une commande, dans l'ordre du cycle de vie du cahier des charges.
 * Les valeurs sont identiques à la contrainte SQL {@code ck_commande_statut}.
 * Les transitions autorisées seront codées au lot 4 (saga).
 */
public enum StatutCommande {
    EN_ATTENTE,
    STOCK_RESERVE,
    CONFIRMEE,
    EN_PREPARATION,
    PRETE,
    EN_LIVRAISON,
    LIVREE,
    ANNULEE
}

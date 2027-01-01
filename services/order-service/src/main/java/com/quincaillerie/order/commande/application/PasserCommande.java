package com.quincaillerie.order.commande.application;

import java.util.List;
import java.util.UUID;

/**
 * Demande de création d'une commande, telle que le cas d'usage la reçoit.
 * Ne contient aucun prix : les prix viennent du catalogue (EF-04).
 */
public record PasserCommande(String clientId, String idempotencyKey, String telephone, List<Ligne> lignes) {

    public record Ligne(UUID produitId, int quantite) {
    }
}

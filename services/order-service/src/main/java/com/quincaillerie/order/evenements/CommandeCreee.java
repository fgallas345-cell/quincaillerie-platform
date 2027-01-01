package com.quincaillerie.order.evenements;

import java.util.List;
import java.util.UUID;

/**
 * Le contenu (« data ») de l'événement commande.creee, version 1 : exactement les champs de
 * {@code contracts/evenements/commande.creee.v1.schema.json}. inventory-service le consomme
 * pour réserver le stock.
 */
public record CommandeCreee(UUID commandeId, List<Ligne> lignes) {

    public static final String TYPE = "commande.creee";

    public record Ligne(UUID produitId, int quantite) {
    }
}

package com.quincaillerie.inventory.stock;

import java.util.List;
import java.util.UUID;

/**
 * Le contenu (« data ») des événements que ce service lit et publie, version 1 : exactement les
 * champs des contrats de contracts/evenements/. Les tests vérifient chaque message publié contre
 * ces contrats, et traitent l'exemple officiel de commande.creee.
 */
public final class Evenements {

    private Evenements() {
    }

    /** Reçu d'order-service : une commande à réserver. */
    public record CommandeCreee(UUID commandeId, List<Ligne> lignes) {

        public static final String TYPE = "commande.creee";

        public record Ligne(UUID produitId, int quantite) {
        }
    }

    /** Publié : tout le stock est réservé. */
    public record StockReserve(UUID commandeId, UUID reservationId) {

        public static final String TYPE = "stock.reserve";
    }

    /** Publié : au moins un produit manque, rien n'est réservé. */
    public record StockRefuse(UUID commandeId, List<ProduitManquant> produitsManquants) {

        public static final String TYPE = "stock.refuse";

        public record ProduitManquant(UUID produitId, int quantiteDemandee, int quantiteDisponible) {
        }
    }
}

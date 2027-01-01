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

    /** Reçu de catalog-service : un nouveau produit, qui doit avoir sa ligne de stock. */
    public record ProduitCree(UUID produitId, String reference) {

        public static final String TYPE = "produit.cree";
    }

    /** Reçu d'order-service : la commande est payée, le stock réservé sort pour de bon. */
    public record CommandeConfirmee(UUID commandeId) {

        public static final String TYPE = "commande.confirmee";
    }

    /** Reçu d'order-service : la commande est annulée, le stock réservé est libéré. */
    public record CommandeAnnulee(UUID commandeId, String motif) {

        public static final String TYPE = "commande.annulee";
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

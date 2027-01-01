package com.quincaillerie.order.evenements;

import java.util.List;
import java.util.UUID;

/**
 * Le contenu (« data ») des événements de la saga, version 1 : exactement les champs des
 * contrats de contracts/evenements/. Les tests vérifient chaque message publié contre ces
 * contrats.
 */
public final class EvenementsSaga {

    private EvenementsSaga() {
    }

    // ---------- Reçus ----------

    /** inventory-service : tout le stock de la commande est réservé. */
    public record StockReserve(UUID commandeId, UUID reservationId) {
        public static final String TYPE = "stock.reserve";
    }

    /** inventory-service : au moins un produit manque, rien n'est réservé. */
    public record StockRefuse(UUID commandeId, List<ProduitManquant> produitsManquants) {
        public static final String TYPE = "stock.refuse";

        public record ProduitManquant(UUID produitId, int quantiteDemandee, int quantiteDisponible) {
        }
    }

    /** payment-service : le client a payé. */
    public record PaiementReussi(UUID commandeId, UUID paiementId) {
        public static final String TYPE = "paiement.reussi";
    }

    /** payment-service : le paiement est refusé. */
    public record PaiementEchoue(UUID commandeId, String motif) {
        public static final String TYPE = "paiement.echoue";
    }

    // ---------- Publiés ----------

    /** Vers payment-service. Le téléphone voyage dans le message, jamais dans les logs. */
    public record PaiementDemande(UUID commandeId, long montant, String telephone) {
        public static final String TYPE = "paiement.demande";
    }

    /** Vers inventory-service : le stock réservé sort pour de bon. */
    public record CommandeConfirmee(UUID commandeId) {
        public static final String TYPE = "commande.confirmee";
    }

    /** Vers inventory-service : le stock réservé est libéré. */
    public record CommandeAnnulee(UUID commandeId, String motif) {
        public static final String TYPE = "commande.annulee";
    }

    /** Vers payment-service : un paiement arrivé sur une commande annulée (R-04). */
    public record RemboursementDemande(UUID commandeId, UUID paiementId) {
        public static final String TYPE = "remboursement.demande";
    }
}

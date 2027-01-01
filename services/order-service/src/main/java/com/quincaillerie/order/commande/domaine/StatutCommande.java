package com.quincaillerie.order.commande.domaine;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Statuts d'une commande, dans l'ordre du cycle de vie du cahier des charges.
 * Les valeurs sont identiques à la contrainte SQL {@code ck_commande_statut}.
 *
 * <p>Le cycle de vie est écrit ici, une seule fois : order-service refuse toute transition
 * absente de ce tableau (cahier des charges). Une commande LIVREE ou ANNULEE ne change plus.
 */
public enum StatutCommande {
    EN_ATTENTE,
    STOCK_RESERVE,
    CONFIRMEE,
    EN_PREPARATION,
    PRETE,
    EN_LIVRAISON,
    LIVREE,
    ANNULEE;

    private static final Map<StatutCommande, Set<StatutCommande>> SUIVANTS = new EnumMap<>(StatutCommande.class);

    static {
        // Annulable tant qu'elle n'est pas payée : stock refusé, paiement refusé, délai dépassé,
        // annulation par le client ou le gérant (EF-08).
        SUIVANTS.put(EN_ATTENTE, EnumSet.of(STOCK_RESERVE, ANNULEE));
        SUIVANTS.put(STOCK_RESERVE, EnumSet.of(CONFIRMEE, ANNULEE));
        // Payée : plus d'annulation (hors périmètre V1), seulement la préparation.
        SUIVANTS.put(CONFIRMEE, EnumSet.of(EN_PREPARATION));
        SUIVANTS.put(EN_PREPARATION, EnumSet.of(PRETE));
        SUIVANTS.put(PRETE, EnumSet.of(EN_LIVRAISON));
        // ANNULEE : troisième échec de livraison (EF-13). Les échecs 1 et 2 seront précisés
        // au lot de la livraison.
        SUIVANTS.put(EN_LIVRAISON, EnumSet.of(LIVREE, ANNULEE));
        SUIVANTS.put(LIVREE, EnumSet.noneOf(StatutCommande.class));
        SUIVANTS.put(ANNULEE, EnumSet.noneOf(StatutCommande.class));
    }

    public boolean peutPasserA(StatutCommande cible) {
        return SUIVANTS.get(this).contains(cible);
    }

    /** Vrai pour LIVREE et ANNULEE : plus aucune transition possible. */
    public boolean estFinal() {
        return SUIVANTS.get(this).isEmpty();
    }
}

package com.quincaillerie.order.securite;

/**
 * Le rôle de l'appelant de la requête en cours.
 *
 * <p>Lots 1 à 4 : lu dans l'en-tête {@code X-Role} ({@link RoleCourantEnTete}), comme dans
 * catalog-service. Lot 5 : lu dans le JWT vérifié, et l'en-tête disparaît.
 */
public interface RoleCourant {

    /** Vrai si l'appelant est le gérant (qui voit et annule toutes les commandes). */
    boolean estGerant();
}

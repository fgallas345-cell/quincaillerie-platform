package com.quincaillerie.order.securite;

/**
 * Donne l'identifiant du client qui fait la requête en cours.
 *
 * <p>Lot 1 : lu dans l'en-tête {@code X-Client-Id} ({@link ClientCourantEnTete}).
 * Lot 5 : lu dans le JWT vérifié (claim {@code sub}), et l'en-tête disparaît.
 */
public interface ClientCourant {

    /**
     * @throws ClientNonIdentifieException si la requête ne dit pas qui est le client
     */
    String identifiant();
}

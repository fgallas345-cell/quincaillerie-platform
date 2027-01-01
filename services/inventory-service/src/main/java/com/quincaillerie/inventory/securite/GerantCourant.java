package com.quincaillerie.inventory.securite;

/**
 * Le gérant qui fait la requête en cours (routes /stocks, réservées au gérant).
 *
 * <p>Lots 1 à 4 : lu dans les en-têtes {@code X-Role} et {@code X-Utilisateur-Id}
 * ({@link GerantCourantEnTete}). Lot 5 : lu dans le JWT vérifié.
 */
public interface GerantCourant {

    /**
     * @return l'identifiant du gérant : l'auteur des mouvements de stock
     * @throws NonAuthentifieException si l'appelant ne dit pas qui il est (401)
     * @throws AccesRefuseException si l'appelant n'est pas le gérant (403)
     */
    String exiger();
}

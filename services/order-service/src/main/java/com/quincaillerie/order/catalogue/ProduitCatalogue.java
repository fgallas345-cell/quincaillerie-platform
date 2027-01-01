package com.quincaillerie.order.catalogue;

import java.util.UUID;

/**
 * Un produit vu par order-service.
 *
 * @param prix  prix unitaire en FCFA
 * @param actif faux si le gérant a désactivé le produit : il n'est plus commandable (EF-02)
 */
public record ProduitCatalogue(UUID id, String nom, long prix, boolean actif) {
}

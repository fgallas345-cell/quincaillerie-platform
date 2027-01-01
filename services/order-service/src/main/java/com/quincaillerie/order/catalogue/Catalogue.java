package com.quincaillerie.order.catalogue;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Ce dont order-service a besoin du catalogue : le nom, le prix et l'état des produits.
 *
 * <p>C'est un « port » : le code métier dépend de cette interface, jamais d'une
 * implémentation précise. Lot 1 : {@link CatalogueEnMemoire}. Lot 3 : un client HTTP
 * vers catalog-service, sans changer une ligne du code métier.
 */
public interface Catalogue {

    /**
     * Cherche plusieurs produits en un seul appel (et pas un appel par produit).
     *
     * @return les produits trouvés, par identifiant ; un identifiant inconnu est absent
     */
    Map<UUID, ProduitCatalogue> trouverProduits(Collection<UUID> ids);
}

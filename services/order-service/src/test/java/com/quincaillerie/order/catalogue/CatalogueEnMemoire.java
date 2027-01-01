package com.quincaillerie.order.catalogue;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Doublure de test du catalogue : des produits fictifs en mémoire.
 *
 * <p>Au lot 1, c'était le catalogue de l'application, en attendant catalog-service. Depuis le
 * lot 3, l'application appelle le vrai catalogue ({@link CatalogueHttp}) ; cette classe ne vit
 * plus que dans les tests de la commande, pour les rendre indépendants d'un autre service.
 * Le client HTTP a ses propres tests, contre un faux serveur (WireMock).
 */
public class CatalogueEnMemoire implements Catalogue {

    // Identifiants fixes, pour pouvoir les utiliser dans les tests et à la main.
    public static final UUID MARTEAU = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID TOURNEVIS = UUID.fromString("00000000-0000-0000-0000-000000000002");
    public static final UUID SAC_CIMENT = UUID.fromString("00000000-0000-0000-0000-000000000003");
    public static final UUID BROUETTE = UUID.fromString("00000000-0000-0000-0000-000000000004");
    /** Produit désactivé par le gérant : sert à tester EF-02. */
    public static final UUID PERCEUSE_RETIREE = UUID.fromString("00000000-0000-0000-0000-000000000005");

    private final Map<UUID, ProduitCatalogue> produits = Stream.of(
                    new ProduitCatalogue(MARTEAU, "Marteau de charpentier 500 g", 4_500, true),
                    new ProduitCatalogue(TOURNEVIS, "Jeu de 6 tournevis", 6_000, true),
                    new ProduitCatalogue(SAC_CIMENT, "Sac de ciment 50 kg", 5_500, true),
                    new ProduitCatalogue(BROUETTE, "Brouette 90 L", 35_000, true),
                    new ProduitCatalogue(PERCEUSE_RETIREE, "Perceuse 600 W (retirée)", 25_000, false))
            .collect(Collectors.toUnmodifiableMap(ProduitCatalogue::id, Function.identity()));

    @Override
    public Map<UUID, ProduitCatalogue> trouverProduits(Collection<UUID> ids) {
        return ids.stream()
                .filter(produits::containsKey)
                .distinct()
                .collect(Collectors.toUnmodifiableMap(Function.identity(), produits::get));
    }
}

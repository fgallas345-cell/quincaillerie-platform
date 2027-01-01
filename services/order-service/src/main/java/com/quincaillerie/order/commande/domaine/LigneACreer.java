package com.quincaillerie.order.commande.domaine;

import java.util.UUID;

/**
 * Données d'une ligne à créer, avec le nom et le prix déjà lus dans le catalogue.
 * Un {@code record} Java : immuable, avec constructeur, accesseurs, equals et toString.
 */
public record LigneACreer(UUID produitId, String nomProduit, long prixUnitaire, int quantite) {
}

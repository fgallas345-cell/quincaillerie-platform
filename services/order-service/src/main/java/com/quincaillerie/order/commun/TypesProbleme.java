package com.quincaillerie.order.commun;

import java.net.URI;

/**
 * Identifiants des types d'erreur (champ {@code type} de la RFC 9457).
 *
 * <p>Un client programme sa réaction sur le {@code type}, jamais sur le texte du
 * {@code title} ou du {@code detail}, qui peut changer ou être traduit. Le domaine
 * {@code .example} est réservé aux exemples (RFC 2606) : il sera remplacé par la vraie
 * adresse de la documentation de l'API quand elle existera.
 */
public final class TypesProbleme {

    private static final String BASE = "https://api.quincaillerie.example/problemes/";

    public static final URI DONNEES_INVALIDES = URI.create(BASE + "donnees-invalides");
    public static final URI CLIENT_NON_IDENTIFIE = URI.create(BASE + "client-non-identifie");
    public static final URI COMMANDE_INTROUVABLE = URI.create(BASE + "commande-introuvable");
    public static final URI PRODUITS_INDISPONIBLES = URI.create(BASE + "produits-indisponibles");
    public static final URI CLE_IDEMPOTENCE_REUTILISEE = URI.create(BASE + "cle-idempotence-reutilisee");
    public static final URI ANNULATION_IMPOSSIBLE = URI.create(BASE + "annulation-impossible");
    public static final URI CATALOGUE_INDISPONIBLE = URI.create(BASE + "catalogue-indisponible");
    public static final URI ERREUR_INTERNE = URI.create(BASE + "erreur-interne");

    private TypesProbleme() {
    }
}

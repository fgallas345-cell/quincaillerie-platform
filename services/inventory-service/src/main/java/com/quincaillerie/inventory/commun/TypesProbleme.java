package com.quincaillerie.inventory.commun;

import java.net.URI;

/**
 * Identifiants des types d'erreur (champ {@code type} de la RFC 9457), même adresse de base que
 * les autres services : un client programme sa réaction sur le {@code type}, jamais sur le texte.
 */
public final class TypesProbleme {

    private static final String BASE = "https://api.quincaillerie.example/problemes/";

    public static final URI DONNEES_INVALIDES = URI.create(BASE + "donnees-invalides");
    public static final URI NON_AUTHENTIFIE = URI.create(BASE + "non-authentifie");
    public static final URI ACCES_REFUSE = URI.create(BASE + "acces-refuse");
    public static final URI ARTICLE_INTROUVABLE = URI.create(BASE + "article-introuvable");
    public static final URI STOCK_INSUFFISANT = URI.create(BASE + "stock-insuffisant");
    public static final URI ERREUR_INTERNE = URI.create(BASE + "erreur-interne");

    private TypesProbleme() {
    }
}

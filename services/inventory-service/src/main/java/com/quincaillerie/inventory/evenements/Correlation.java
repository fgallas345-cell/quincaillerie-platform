package com.quincaillerie.inventory.evenements;

/**
 * Le correlationId dans les logs (MDC). Ici, il ne vient pas d'un en-tête HTTP mais de
 * l'enveloppe de chaque message reçu : toutes les lignes de log écrites pendant le traitement
 * d'un message portent l'identifiant de la commande concernée.
 */
public final class Correlation {

    /** Même nom de clé que dans les autres services : une seule recherche dans Grafana. */
    public static final String CLE_MDC = "correlationId";

    private Correlation() {
    }
}

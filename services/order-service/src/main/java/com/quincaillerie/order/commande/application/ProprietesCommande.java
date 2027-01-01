package com.quincaillerie.order.commande.application;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Règles de délai des commandes (préfixe « commande » dans application.yml).
 *
 * @param delaiPaiement        temps laissé au client pour payer, à partir de la demande de
 *                             paiement (cahier des charges : 15 minutes, EF-09)
 * @param intervalleExpiration fréquence de la tâche qui annule les commandes impayées
 */
@ConfigurationProperties("commande")
public record ProprietesCommande(
        @DefaultValue("15m") Duration delaiPaiement,
        @DefaultValue("1m") Duration intervalleExpiration) {
}

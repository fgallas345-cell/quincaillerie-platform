package com.quincaillerie.order.catalogue;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réglages de l'appel à catalog-service (préfixe « catalogue » dans application.yml).
 *
 * <p>Un {@code record} : Spring remplit les valeurs au démarrage, puis plus rien ne peut les
 * modifier. Une valeur mal écrite (« 2 secondes » au lieu de « 2s ») arrête le démarrage.
 *
 * @param url           adresse de catalog-service
 * @param delaiConnexion temps maximum pour établir la connexion TCP
 * @param delaiReponse   temps maximum pour recevoir la réponse (cahier des charges : 2 s)
 */
@ConfigurationProperties("catalogue")
public record ProprietesCatalogue(
        @DefaultValue("http://localhost:8082") URI url,
        @DefaultValue("1s") Duration delaiConnexion,
        @DefaultValue("2s") Duration delaiReponse) {
}

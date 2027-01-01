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
 * @param url            adresse de catalog-service
 * @param delaiConnexion temps maximum pour établir la connexion TCP
 * @param delaiReponse   temps maximum pour recevoir la réponse (cahier des charges : 2 s)
 * @param disjoncteur    réglages du disjoncteur
 */
@ConfigurationProperties("catalogue")
public record ProprietesCatalogue(
        @DefaultValue("http://localhost:8082") URI url,
        @DefaultValue("1s") Duration delaiConnexion,
        @DefaultValue("2s") Duration delaiReponse,
        @DefaultValue Disjoncteur disjoncteur) {

    /**
     * Le disjoncteur compte les échecs sur les {@code fenetre} derniers appels. Au-delà de
     * {@code tauxEchec} % (et sur {@code appelsMinimum} appels au moins), il s'ouvre : plus
     * aucun appel pendant {@code dureeOuvert}, réponse 503 immédiate. Ensuite, il laisse
     * passer {@code appelsEssai} appels d'essai pour savoir si le catalogue est revenu.
     */
    public record Disjoncteur(
            @DefaultValue("50") float tauxEchec,
            @DefaultValue("10") int fenetre,
            @DefaultValue("5") int appelsMinimum,
            @DefaultValue("10s") Duration dureeOuvert,
            @DefaultValue("2") int appelsEssai) {
    }
}

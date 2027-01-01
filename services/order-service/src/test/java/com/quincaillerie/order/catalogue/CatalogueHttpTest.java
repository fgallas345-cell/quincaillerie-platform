package com.quincaillerie.order.catalogue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.quincaillerie.order.web.FiltreCorrelationId;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Le client HTTP du catalogue, face à un faux catalog-service (WireMock) : réponse normale,
 * lenteur, erreur, connexion refusée. Pas de Spring ni de base : quelques centaines de
 * millisecondes pour toutes les pannes.
 */
class CatalogueHttpTest {

    private static final UUID MARTEAU = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PERCEUSE = UUID.fromString("00000000-0000-0000-0000-000000000005");

    /** Même forme de réponse que catalog-service, avec des champs en plus, ignorés. */
    private static final String REPONSE = """
            { "contenu": [
                { "id": "%s", "reference": "MRT-500", "nom": "Marteau de charpentier 500 g",
                  "prix": 4500, "actif": true, "version": 3, "categorie": { "code": "outillage" } },
                { "id": "%s", "reference": "PRC-600", "nom": "Perceuse 600 W",
                  "prix": 25000, "actif": false, "version": 1, "categorie": { "code": "outillage" } } ],
              "page": 0, "taille": 2, "totalElements": 2, "totalPages": 1 }
            """.formatted(MARTEAU, PERCEUSE);

    private WireMockServer catalogue;

    @BeforeEach
    void demarrerFauxCatalogue() {
        catalogue = new WireMockServer(options().dynamicPort());
        catalogue.start();
    }

    @AfterEach
    void arreterFauxCatalogue() {
        catalogue.stop();
        MDC.clear();
    }

    /**
     * Délai de 1 s : court, pour que le test de lenteur reste rapide, mais avec de la marge.
     * À 300 ms, le PREMIER test échouait : le premier appel d'une JVM charge à froid le client
     * HTTP, Jackson et WireMock, ce qui prend plus de 300 ms. Un test qui dépend de son ordre
     * d'exécution est instable, et un test instable finit ignoré.
     */
    private CatalogueHttp client(URI url) {
        return client(url, DisjoncteurCatalogueConfig.creer(REGLAGES_PAR_DEFAUT));
    }

    private CatalogueHttp client(URI url, CircuitBreaker disjoncteur) {
        return new CatalogueHttp(RestClient.builder(),
                new ProprietesCatalogue(url, Duration.ofSeconds(1), Duration.ofSeconds(1), REGLAGES_PAR_DEFAUT),
                disjoncteur);
    }

    /** Les réglages de production (application.yml). */
    private static final ProprietesCatalogue.Disjoncteur REGLAGES_PAR_DEFAUT =
            new ProprietesCatalogue.Disjoncteur(50, 10, 5, Duration.ofSeconds(10), 2);

    /** Réglages courts pour tester le disjoncteur vite : 4 appels, ouvert 300 ms, 1 essai. */
    private static final ProprietesCatalogue.Disjoncteur REGLAGES_RAPIDES =
            new ProprietesCatalogue.Disjoncteur(50, 4, 4, Duration.ofMillis(300), 1);

    private CatalogueHttp client() {
        return client(URI.create(catalogue.baseUrl()));
    }

    @Test
    void litNomPrixEtEtatEnUnSeulAppel() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(REPONSE)));

        Map<UUID, ProduitCatalogue> produits = client().trouverProduits(List.of(MARTEAU, PERCEUSE));

        assertThat(produits).containsOnlyKeys(MARTEAU, PERCEUSE);
        assertThat(produits.get(MARTEAU))
                .isEqualTo(new ProduitCatalogue(MARTEAU, "Marteau de charpentier 500 g", 4_500, true));
        assertThat(produits.get(PERCEUSE).actif()).isFalse();
        // Un seul appel, avec tous les identifiants, triés (même URL pour la même commande).
        catalogue.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/produits"))
                .withQueryParam("ids", equalTo(MARTEAU + "," + PERCEUSE)));
    }

    @Test
    void transmetLeCorrelationIdDeLaRequeteEnCours() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(REPONSE)));
        MDC.put(FiltreCorrelationId.CLE_MDC, "suivi-inter-services-42");

        client().trouverProduits(List.of(MARTEAU));

        catalogue.verify(getRequestedFor(urlPathEqualTo("/api/v1/produits"))
                .withHeader(FiltreCorrelationId.EN_TETE, equalTo("suivi-inter-services-42")));
    }

    @Test
    void nAppellePasLeCatalogueSansProduit() {
        assertThat(client().trouverProduits(List.of())).isEmpty();

        assertThat(catalogue.getAllServeEvents()).isEmpty();
    }

    @Test
    void ignoreUnProduitQuiNAPasEteDemande() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(REPONSE)));

        assertThat(client().trouverProduits(List.of(MARTEAU))).containsOnlyKeys(MARTEAU);
    }

    @Test
    void unCatalogueTropLentDonneIndisponibleSansAttendrePlusQueLeDelai() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withFixedDelay(3_000).withBody(REPONSE)));

        long debut = System.nanoTime();
        assertThatThrownBy(() -> client().trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
        long attenteMs = (System.nanoTime() - debut) / 1_000_000;

        // Délai réglé à 1 s : on abandonne bien avant les 3 s du faux catalogue.
        assertThat(attenteMs).isLessThan(2_000);
    }

    @Test
    void uneErreur503DuCatalogueDonneIndisponible() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client().trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
    }

    @Test
    void uneConnexionCoupeeDonneIndisponible() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> client().trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
    }

    @Test
    void unCatalogueArreteDonneIndisponible() throws IOException {
        int portLibre;
        try (var socket = new ServerSocket(0)) {
            portLibre = socket.getLocalPort();
        }
        // Rien n'écoute sur ce port : connexion refusée, comme un service arrêté.

        assertThatThrownBy(() -> client(URI.create("http://localhost:" + portLibre)).trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
    }

    @Test
    void uneErreur4xxNEstPasUnePanneDuCatalogueMaisUnBugDeNotreCote() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(400)));

        assertThatThrownBy(() -> client().trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(HttpClientErrorException.class);
    }

    @Test
    void lExceptionDonneUn503AvecRetryAfter() {
        var exception = new CatalogueIndisponibleException(new IOException("test"));

        assertThat(exception.getStatusCode().value()).isEqualTo(503);
        assertThat(exception.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(exception.getBody().getType()).hasToString(
                "https://api.quincaillerie.example/problemes/catalogue-indisponible");
    }

    // ---------- Disjoncteur ----------

    @Test
    void apresTropDEchecsLeDisjoncteurSOuvreEtNAppellePlusLeCatalogue() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));
        CircuitBreaker disjoncteur = DisjoncteurCatalogueConfig.creer(REGLAGES_RAPIDES);
        CatalogueHttp client = client(URI.create(catalogue.baseUrl()), disjoncteur);

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> client.trouverProduits(List.of(MARTEAU)))
                    .isInstanceOf(CatalogueIndisponibleException.class);
        }
        assertThat(disjoncteur.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Ouvert : 503 sans appel réseau. Le faux catalogue n'a reçu que les 4 premiers appels.
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> client.trouverProduits(List.of(MARTEAU)))
                    .isInstanceOf(CatalogueIndisponibleException.class);
        }
        catalogue.verify(4, getRequestedFor(urlPathEqualTo("/api/v1/produits")));
    }

    @Test
    void disjoncteurOuvertFaceAUnCatalogueFigeLaReponseEstImmediate() {
        // Catalogue figé : sans disjoncteur, chaque appel attendrait le délai de 1 s.
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withFixedDelay(3_000).withBody(REPONSE)));
        CircuitBreaker disjoncteur = DisjoncteurCatalogueConfig.creer(REGLAGES_RAPIDES);
        disjoncteur.transitionToOpenState();
        CatalogueHttp client = client(URI.create(catalogue.baseUrl()), disjoncteur);

        long debut = System.nanoTime();
        assertThatThrownBy(() -> client.trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
        long attenteMs = (System.nanoTime() - debut) / 1_000_000;

        assertThat(attenteMs).isLessThan(100);
    }

    @Test
    void apresLaDureeDOuvertureUnAppelDEssaiRefermeLeDisjoncteurSiLeCatalogueEstRevenu()
            throws InterruptedException {
        CircuitBreaker disjoncteur = DisjoncteurCatalogueConfig.creer(REGLAGES_RAPIDES);
        disjoncteur.transitionToOpenState();
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(REPONSE)));
        CatalogueHttp client = client(URI.create(catalogue.baseUrl()), disjoncteur);

        Thread.sleep(400); // plus que les 300 ms d'ouverture

        assertThat(client.trouverProduits(List.of(MARTEAU))).containsKey(MARTEAU);
        assertThat(disjoncteur.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void unAppelDEssaiQuiEchoueRouvreLeDisjoncteur() throws InterruptedException {
        CircuitBreaker disjoncteur = DisjoncteurCatalogueConfig.creer(REGLAGES_RAPIDES);
        disjoncteur.transitionToOpenState();
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));
        CatalogueHttp client = client(URI.create(catalogue.baseUrl()), disjoncteur);

        Thread.sleep(400);

        assertThatThrownBy(() -> client.trouverProduits(List.of(MARTEAU)))
                .isInstanceOf(CatalogueIndisponibleException.class);
        assertThat(disjoncteur.getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    void desErreurs4xxNOuvrentPasLeDisjoncteur() {
        catalogue.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(400)));
        CircuitBreaker disjoncteur = DisjoncteurCatalogueConfig.creer(REGLAGES_RAPIDES);
        CatalogueHttp client = client(URI.create(catalogue.baseUrl()), disjoncteur);

        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> client.trouverProduits(List.of(MARTEAU)))
                    .isInstanceOf(HttpClientErrorException.class);
        }

        // Un bug de notre côté ne doit pas couper l'accès à un catalogue qui fonctionne.
        assertThat(disjoncteur.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        catalogue.verify(8, getRequestedFor(urlPathEqualTo("/api/v1/produits")));
    }
}

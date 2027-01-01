package com.quincaillerie.order.commande.api;

import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.quincaillerie.order.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * La commande avec le VRAI client HTTP du catalogue (pas la doublure en mémoire), face à un
 * faux catalog-service (WireMock), sur un vrai PostgreSQL.
 *
 * <p>Ce contexte Spring est différent des autres tests (pas de CatalogueDeTestConfiguration) :
 * il démarre son propre PostgreSQL, quelques secondes de plus.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CommandeAvecCatalogueHttpTests {

    private static final UUID MARTEAU = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final WireMockServer CATALOGUE = new WireMockServer(options().dynamicPort());

    static {
        CATALOGUE.start();
    }

    /** Dit à l'application où se trouve « catalog-service » : le faux, sur son port au hasard. */
    @DynamicPropertySource
    static void adresseDuCatalogue(DynamicPropertyRegistry proprietes) {
        proprietes.add("catalogue.url", CATALOGUE::baseUrl);
    }

    @AfterAll
    static void arreterLeCatalogue() {
        CATALOGUE.stop();
    }

    @Autowired
    private MockMvcTester mvc;

    private String client;

    @BeforeEach
    void nouveauClient() {
        client = "client-" + UUID.randomUUID();
    }

    @AfterEach
    void viderLeFauxCatalogue() {
        CATALOGUE.resetAll();
    }

    @Test
    void laCommandeEstCreeeAuPrixDuVraiCatalogueEtLeCorrelationIdEstTransmis() {
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        { "contenu": [ { "id": "%s", "nom": "Marteau de charpentier 500 g",
                                         "prix": 4500, "actif": true } ] }
                        """.formatted(MARTEAU))));

        MvcTestResult reponse = passer("suivi-commande-catalogue-1");

        assertThat(reponse).hasStatus(HttpStatus.ACCEPTED);
        assertThat(reponse).bodyJson().extractingPath("$.montantTotal").isEqualTo(9_000);
        CATALOGUE.verify(getRequestedFor(urlPathEqualTo("/api/v1/produits"))
                .withHeader("X-Correlation-Id", equalTo("suivi-commande-catalogue-1")));
    }

    @Test
    void catalogueEnPanneDonne503AvecRetryAfterEtAucuneCommande() {
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));

        MvcTestResult reponse = passer("suivi-panne-catalogue-2");

        assertThat(reponse).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(reponse).headers().hasValue("Retry-After", "5");
        assertThat(reponse).bodyJson().extractingPath("$.type")
                .isEqualTo("https://api.quincaillerie.example/problemes/catalogue-indisponible");
        assertThat(reponse).bodyJson().extractingPath("$.correlationId").isEqualTo("suivi-panne-catalogue-2");
        // Cahier des charges, R-08 : aucune commande créée.
        assertThat(mvc.get().uri("/api/v1/commandes").header("X-Client-Id", client))
                .bodyJson().extractingPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void apresLaPanneLaMemeCleCreeLaCommande() {
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));
        assertThat(passer("suivi-reprise-3")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

        // Le catalogue revient ; le client réessaie avec la MÊME Idempotency-Key.
        CATALOGUE.resetAll();
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody("""
                        { "contenu": [ { "id": "%s", "nom": "Marteau", "prix": 4500, "actif": true } ] }
                        """.formatted(MARTEAU))));

        assertThat(passer("suivi-reprise-3")).hasStatus(HttpStatus.ACCEPTED);
        assertThat(mvc.get().uri("/api/v1/commandes").header("X-Client-Id", client))
                .bodyJson().extractingPath("$.totalElements").isEqualTo(1);
    }

    private final String cle = UUID.randomUUID().toString();

    private MvcTestResult passer(String correlationId) {
        return mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", client)
                .header("Idempotency-Key", cle)
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "%s", "quantite": 2 } ] }
                        """.formatted(MARTEAU))
                .exchange();
    }
}

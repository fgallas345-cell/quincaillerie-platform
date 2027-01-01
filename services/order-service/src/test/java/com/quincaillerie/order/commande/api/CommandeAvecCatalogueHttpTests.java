package com.quincaillerie.order.commande.api;

import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.quincaillerie.order.TestcontainersConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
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

    private static final UUID MARTEAU = UUID.fromString("00000000-0000-4000-8000-000000000001");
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

    /** Le disjoncteur de l'application : unique, partagé par toutes les requêtes. */
    @Autowired
    private CircuitBreaker disjoncteur;

    private String client;

    @BeforeEach
    void nouveauClient() {
        client = "client-" + UUID.randomUUID();
    }

    @AfterEach
    void remettreAZero() {
        CATALOGUE.resetAll();
        // Sans cette remise à zéro, un test qui ouvre le disjoncteur ferait échouer les suivants.
        disjoncteur.reset();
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

@Test
    void r08ApresPlusieursEchecsLesCommandesRecoivent503ImmediatementMemeFaceAUnCatalogueFige() {
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits")).willReturn(aResponse().withStatus(503)));
        // 5 échecs : le minimum d'appels avant que le disjoncteur puisse s'ouvrir.
        for (int i = 0; i < 5; i++) {
            assertThat(passerAvecCle(UUID.randomUUID().toString())).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        }
        assertThat(disjoncteur.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        // Le catalogue se fige : sans disjoncteur, chaque commande attendrait 2 s.
        CATALOGUE.resetAll();
        CATALOGUE.stubFor(get(urlPathEqualTo("/api/v1/produits"))
                .willReturn(aResponse().withFixedDelay(5_000).withStatus(200)));
        long debut = System.nanoTime();
        MvcTestResult reponse = passerAvecCle(UUID.randomUUID().toString());
        long attenteMs = (System.nanoTime() - debut) / 1_000_000;

        assertThat(reponse).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(attenteMs).isLessThan(500);
        // Aucun appel n'est parti vers le catalogue figé, et aucune commande n'a été créée.
        CATALOGUE.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/produits")));
        assertThat(mvc.get().uri("/api/v1/commandes").header("X-Client-Id", client))
                .bodyJson().extractingPath("$.totalElements").isEqualTo(0);
    }

    @Test
    void unIdentifiantNonConformeDonne400SansAppelerLeCatalogue() {
        MvcTestResult reponse = mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", client)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "00000000-0000-0000-0000-000000000001", "quantite": 1 } ] }
                        """)
                .exchange();

        // Avant la correction : 500, car le catalogue répondait 400 à notre appel.
        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reponse).bodyJson().extractingPath("$.erreurs[0].champ").isEqualTo("lignes[0].produitId");
        CATALOGUE.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/produits")));
    }

    private final String cle = UUID.randomUUID().toString();

    private MvcTestResult passer(String correlationId) {
        return passerAvecCle(cle, correlationId);
    }

    private MvcTestResult passerAvecCle(String idempotencyKey) {
        return passerAvecCle(idempotencyKey, "suivi-" + idempotencyKey);
    }

    private MvcTestResult passerAvecCle(String idempotencyKey, String correlationId) {
        return mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", client)
                .header("Idempotency-Key", idempotencyKey)
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "%s", "quantite": 2 } ] }
                        """.formatted(MARTEAU))
                .exchange();
    }
}

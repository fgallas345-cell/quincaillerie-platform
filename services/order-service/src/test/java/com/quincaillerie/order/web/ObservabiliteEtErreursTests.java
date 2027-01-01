package com.quincaillerie.order.web;

import java.util.UUID;

import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Identifiant de corrélation, format des erreurs (RFC 9457) et logs JSON.
 * Mêmes annotations que CommandeApiTests : Spring réutilise le même contexte et le même
 * conteneur PostgreSQL, au lieu d'en démarrer un nouveau.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
@ExtendWith(OutputCaptureExtension.class)
class ObservabiliteEtErreursTests {

    private static final String URL = "/api/v1/commandes";
    private static final String TYPES = "https://api.quincaillerie.example/problemes/";

    @Autowired
    private MockMvcTester mvc;

    // ---------- Identifiant de corrélation ----------

    @Test
    void unIdentifiantDeCorrelationEstCreeSiLAppelantNEnDonnePas() {
        MvcTestResult reponse = mvc.get().uri(URL).header("X-Client-Id", "awa").exchange();

        assertThat(reponse).headers().containsHeader(FiltreCorrelationId.EN_TETE);
        assertThat(reponse.getResponse().getHeader(FiltreCorrelationId.EN_TETE))
                .matches("[0-9a-f-]{36}");
    }

    @Test
    void lIdentifiantDeCorrelationRecuEstConserve() {
        MvcTestResult reponse = mvc.get().uri(URL)
                .header("X-Client-Id", "awa")
                .header(FiltreCorrelationId.EN_TETE, "appel-gateway-1234")
                .exchange();

        assertThat(reponse).headers().hasValue(FiltreCorrelationId.EN_TETE, "appel-gateway-1234");
    }

    @Test
    void unIdentifiantDeCorrelationMalFormeEstRemplace() {
        MvcTestResult reponse = mvc.get().uri(URL)
                .header("X-Client-Id", "awa")
                .header(FiltreCorrelationId.EN_TETE, "fausse ligne\n{\"niveau\":\"ERROR\"}")
                .exchange();

        assertThat(reponse.getResponse().getHeader(FiltreCorrelationId.EN_TETE)).matches("[0-9a-f-]{36}");
    }

    // ---------- Problem Details ----------

    @Test
    void unCorpsInvalideDonneLaListeDesChampsEnErreur() {
        MvcTestResult reponse = passer("""
                { "telephone": "abc",
                  "lignes": [ { "produitId": "%s", "quantite": 0 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU), "cle-valide-0001");

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(reponse).bodyJson().extractingPath("$.type").isEqualTo(TYPES + "donnees-invalides");
        assertThat(reponse).bodyJson().extractingPath("$.instance").isEqualTo(URL);
        assertThat(reponse).bodyJson().extractingPath("$.erreurs[*].champ").asArray()
                .containsExactly("lignes[0].quantite", "telephone");
    }

    @Test
    void uneIdempotencyKeyInvalideEstNommeeCommeLEnTeteHttp() {
        MvcTestResult reponse = passer("""
                { "telephone": "770000001", "lignes": [ { "produitId": "%s", "quantite": 1 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU), "court");

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reponse).bodyJson().extractingPath("$.erreurs[0].champ").isEqualTo("Idempotency-Key");
    }

    @Test
    void uneTailleDePageInvalideEstNommeeCommeLeParametreDUrl() {
        MvcTestResult reponse = mvc.get().uri(URL + "?taille=500").header("X-Client-Id", "awa").exchange();

        assertThat(reponse).bodyJson().extractingPath("$.erreurs[0].champ").isEqualTo("taille");
    }

    @Test
    void chaqueErreurPorteLeCorrelationIdDeLaRequete() {
        MvcTestResult reponse = mvc.get().uri(URL + "/{id}", UUID.randomUUID())
                .header("X-Client-Id", "awa")
                .header(FiltreCorrelationId.EN_TETE, "suivi-erreur-5678")
                .exchange();

        assertThat(reponse).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(reponse).bodyJson().extractingPath("$.type").isEqualTo(TYPES + "commande-introuvable");
        assertThat(reponse).bodyJson().extractingPath("$.correlationId").isEqualTo("suivi-erreur-5678");
    }

    @Test
    void uneRouteInconnueRepond404AuFormatProblemDetails() {
        MvcTestResult reponse = mvc.get().uri("/api/v1/inexistant").exchange();

        assertThat(reponse).hasStatus(HttpStatus.NOT_FOUND).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void unJsonIllisibleRepond400AuFormatProblemDetails() {
        MvcTestResult reponse = passer("{ pas du json", "cle-valide-0002");

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        // Un message qui aide, et pas seulement « Failed to read request ».
        assertThat(reponse).bodyJson().extractingPath("$.type")
                .isEqualTo("https://api.quincaillerie.example/problemes/donnees-invalides");
        assertThat(reponse).bodyJson().extractingPath("$.detail").asString().contains("JSON mal formé");
    }

    // ---------- Logs JSON ----------

    @Test
    void laCreationDUneCommandeProduitUnLogJsonSansLeTelephone(CapturedOutput sortie) {
        passer("""
                { "telephone": "779998877", "lignes": [ { "produitId": "%s", "quantite": 1 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU), "cle-log-" + UUID.randomUUID(),
                "log-commande-9012");

        String ligne = sortie.getOut().lines()
                .filter(l -> l.contains("Commande créée") && l.contains("log-commande-9012"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Log « Commande créée » introuvable"));
        assertThat(ligne).startsWith("{").endsWith("}");
        assertThat(ligne).contains("\"correlationId\":\"log-commande-9012\"");
        assertThat(ligne).contains("\"commandeId\":").contains("\"montantTotal\":4500");
        assertThat(ligne).contains("\"service\":{\"name\":\"order-service\"}");
        assertThat(sortie.getOut()).doesNotContain("779998877");
    }

    // ---------- Outils ----------

    private MvcTestResult passer(String corps, String cle) {
        return passer(corps, cle, null);
    }

    private MvcTestResult passer(String corps, String cle, String correlationId) {
        var requete = mvc.post().uri(URL)
                .header("X-Client-Id", "client-" + UUID.randomUUID())
                .header("Idempotency-Key", cle)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corps);
        if (correlationId != null) {
            requete = requete.header(FiltreCorrelationId.EN_TETE, correlationId);
        }
        return requete.exchange();
    }
}

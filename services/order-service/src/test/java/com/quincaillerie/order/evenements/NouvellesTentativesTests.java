package com.quincaillerie.order.evenements;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import com.quincaillerie.order.commande.application.SagaCommande;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.CannotCreateTransactionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Les nouvelles tentatives espacées (ADR-0010), sur un vrai RabbitMQ : un échec passager ne fait
 * pas perdre le message, il repasse par la file « .attente » (500 ms dans les tests, 10 s en
 * vrai). La saga est la vraie, « espionnée » (@MockitoSpyBean) pour lui faire échouer un appel
 * comme si la base était momentanément indisponible.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
class NouvellesTentativesTests {

    private static final Duration ATTENTE_MAX = Duration.ofSeconds(20);

    @MockitoSpyBean
    private SagaCommande saga;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unEchecPassagerEstRetenteApresLeDelaiSansPerdreLeMessage() {
        UUID commande = passerCommande();
        doThrow(new CannotCreateTransactionException("Base indisponible (simulation)"))
                .doCallRealMethod()
                .when(saga).stockReserve(any(), any());
        Instant envoi = Instant.now();

        envoyer("stock.reserve", """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(commande, UUID.randomUUID()));

        attendre(() -> "STOCK_RESERVE".equals(statut(commande)), "commande STOCK_RESERVE");
        // Premier essai en échec, second essai après le délai de la file d'attente.
        assertThat(Duration.between(envoi, Instant.now()))
                .isGreaterThanOrEqualTo(Duration.ofMillis(TestcontainersConfiguration.DELAI_ATTENTE_MS));
        verify(saga, times(2)).stockReserve(any(), any());
        // L'effet n'a eu lieu qu'une fois : un seul paiement demandé.
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM outbox WHERE type = 'paiement.demande' AND contenu->'data'->>'commandeId' = ?
                """, Long.class, commande.toString())).isEqualTo(1L);
    }

    @Test
    void apresCinqTentativesLeMessageVaDansLaFileMorteAvecSonCompteur() {
        UUID commande = passerCommande();
        doThrow(new CannotCreateTransactionException("Base indisponible (simulation)"))
                .when(saga).stockRefuse(any(), any());

        envoyer("stock.refuse", """
                { "commandeId": "%s", "produitsManquants": [
                  { "produitId": "%s", "quantiteDemandee": 2, "quantiteDisponible": 0 } ] }"""
                .formatted(commande, CatalogueEnMemoire.MARTEAU));

        Message mort = attendreFileMorte(commande.toString());
        assertThat(NouvellesTentatives.tentativesFaites(mort)).isEqualTo(5);
        // 1 essai + 5 nouvelles tentatives, puis plus rien.
        verify(saga, times(6)).stockRefuse(any(), any());
        assertThat(statut(commande)).isEqualTo("EN_ATTENTE");
    }

    // ---------- Outils ----------

    private UUID passerCommande() {
        var reponse = mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", "client-tentatives")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "%s", "quantite": 2 } ] }
                        """.formatted(CatalogueEnMemoire.MARTEAU))
                .exchange();
        try {
            return UUID.fromString(JsonPath.read(reponse.getResponse().getContentAsString(), "$.id"));
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void envoyer(String type, String data) {
        String enveloppe = """
                { "eventId": "%s", "type": "%s", "version": 1, "occurredAt": "%s",
                  "correlationId": "tentatives-tests", "data": %s }"""
                .formatted(UUID.randomUUID(), type, Instant.now(), data);
        assertThat(ContratsEvenements.violations(type, enveloppe)).isEmpty();
        rabbit.send("commerce.events", type, MessageBuilder.withBody(enveloppe.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).build());
    }

    private String statut(UUID commande) {
        return jdbc.queryForObject("SELECT statut FROM commande WHERE id = ?", String.class, commande);
    }

    private Message attendreFileMorte(String contenu) {
        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (System.nanoTime() < limite) {
            Message message = rabbit.receive(TestcontainersConfiguration.FILE_MORTE, 500);
            if (message != null && new String(message.getBody(), StandardCharsets.UTF_8).contains(contenu)) {
                return message;
            }
        }
        throw new AssertionError("Rien dans la file morte contenant " + contenu);
    }

    private static void attendre(java.util.function.BooleanSupplier condition, String description) {
        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (System.nanoTime() < limite) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("Attendu en " + ATTENTE_MAX + " : " + description);
    }
}

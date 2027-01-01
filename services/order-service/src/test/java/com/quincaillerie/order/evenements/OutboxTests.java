package com.quincaillerie.order.evenements;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * L'outbox de bout en bout, sur un vrai PostgreSQL et un vrai RabbitMQ (ADR-0008) : la
 * commande et son événement sont enregistrés ensemble, puis le relais publie l'événement, y
 * compris après une panne de RabbitMQ (R-06).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
class OutboxTests {

    private static final Duration ATTENTE_MAX = Duration.ofSeconds(20);

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Outbox outbox;

    @Autowired
    private RabbitMQContainer conteneurRabbit;

    @Test
    void laCommandeCreeePublieUnEvenementConformeAuContrat() {
        String client = "client-" + UUID.randomUUID();
        String commandeId = JsonPath.read(corps(passer(client, UUID.randomUUID().toString(), "outbox-suivi-0001")), "$.id");

        Message message = attendreEvenementDe(commandeId);

        String json = new String(message.getBody(), StandardCharsets.UTF_8);
        // Le message respecte contracts/evenements/commande.creee.v1.schema.json.
        assertThat(ContratsEvenements.violations("commande.creee", json)).isEmpty();
        assertThat((String) JsonPath.read(json, "$.correlationId")).isEqualTo("outbox-suivi-0001");
        assertThat((Integer) JsonPath.read(json, "$.data.lignes[0].quantite")).isEqualTo(2);
        // Propriétés AMQP : les consommateurs s'en servent sans ouvrir le JSON.
        var proprietes = message.getMessageProperties();
        assertThat(proprietes.getReceivedRoutingKey()).isEqualTo("commande.creee");
        assertThat(proprietes.getMessageId()).isEqualTo(JsonPath.read(json, "$.eventId"));
        assertThat(proprietes.getContentType()).isEqualTo("application/json");
        assertThat(proprietes.getCorrelationId()).isEqualTo("outbox-suivi-0001");
        assertThat(proprietes.getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        // Et la ligne de l'outbox est marquée publiée.
        assertThat(jdbc.queryForObject("SELECT publie_le IS NOT NULL FROM outbox WHERE contenu->'data'->>'commandeId' = ?",
                Boolean.class, commandeId)).isTrue();
    }

    @Test
    void rejouerLaMemeCommandeNePublieAucunEvenementDePlus() {
        String client = "client-" + UUID.randomUUID();
        String cle = UUID.randomUUID().toString();
        String commandeId = JsonPath.read(corps(passer(client, cle, "outbox-rejeu-0002")), "$.id");
        passer(client, cle, "outbox-rejeu-0002");
        passer(client, cle, "outbox-rejeu-0002");

        assertThat(evenementsDe(commandeId)).isEqualTo(1);
    }

    @Test
    void uneCommandeRefuseeNePublieRien() {
        long avant = jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class);

        MvcTestResult reponse = mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", "client-" + UUID.randomUUID())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "%s", "quantite": 1 } ] }
                        """.formatted(CatalogueEnMemoire.PERCEUSE_RETIREE))
                .exchange();

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox", Long.class)).isEqualTo(avant);
    }

    @Test
    void lOutboxRefuseDEcrireHorsDUneTransaction() {
        // Propagation.MANDATORY : sans transaction, l'événement pourrait être enregistré sans
        // sa donnée (ou l'inverse). L'erreur est immédiate plutôt que silencieuse.
        assertThatThrownBy(() -> outbox.enregistrer("commande.creee", "peu importe"))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void r06RabbitMqIndisponibleLaCommandeEstEnregistreeEtLEvenementPartAuRetour() throws InterruptedException {
        var docker = DockerClientFactory.instance().client();
        String client = "client-" + UUID.randomUUID();
        String commandeId;
        // RabbitMQ figé : les connexions ne répondent plus (comme un courtier saturé ou coupé).
        docker.pauseContainerCmd(conteneurRabbit.getContainerId()).exec();
        try {
            MvcTestResult reponse = passer(client, UUID.randomUUID().toString(), "outbox-r06-0003");

            // La commande est acceptée et enregistrée, sans attendre RabbitMQ.
            assertThat(reponse).hasStatus(HttpStatus.ACCEPTED);
            commandeId = JsonPath.read(corps(reponse), "$.id");
            Thread.sleep(3_000);
            // L'événement attend dans l'outbox.
            assertThat(jdbc.queryForObject("SELECT publie_le IS NULL FROM outbox WHERE contenu->'data'->>'commandeId' = ?",
                    Boolean.class, commandeId)).isTrue();
        } finally {
            docker.unpauseContainerCmd(conteneurRabbit.getContainerId()).exec();
        }

        // RabbitMQ revient : le relais publie l'événement, sans intervention.
        Message message = attendreEvenementDe(commandeId);
        assertThat(ContratsEvenements.violations("commande.creee",
                new String(message.getBody(), StandardCharsets.UTF_8))).isEmpty();
        // Remarque : pendant une pause courte, le relais attend l'accusé de réception (5 s au
        // plus) ; au dégel, l'envoi réussit sans qu'un échec soit compté. Au-delà de 5 s,
        // l'attente échoue, l'échec est noté dans l'outbox (tentatives) et l'envoi est retenté.
    }

    // ---------- Outils ----------

    private MvcTestResult passer(String client, String cle, String correlationId) {
        return mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", client)
                .header("Idempotency-Key", cle)
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "770000001",
                          "lignes": [ { "produitId": "%s", "quantite": 2 } ] }
                        """.formatted(CatalogueEnMemoire.MARTEAU))
                .exchange();
    }

    /**
     * Lit la file de test jusqu'à trouver le commande.creee de cette commande. Les messages
     * des autres commandes (d'autres tests) sont lus et ignorés.
     */
    private Message attendreEvenementDe(String commandeId) {
        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (System.nanoTime() < limite) {
            Message message = rabbit.receive(TestcontainersConfiguration.FILE_DE_TEST, 1_000);
            if (message != null && new String(message.getBody(), StandardCharsets.UTF_8).contains(commandeId)) {
                return message;
            }
        }
        throw new AssertionError("Aucun commande.creee reçu pour " + commandeId + " en " + ATTENTE_MAX);
    }

    private long evenementsDe(String commandeId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox WHERE contenu->'data'->>'commandeId' = ?",
                Long.class, commandeId);
    }

    private static String corps(MvcTestResult reponse) {
        try {
            return reponse.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

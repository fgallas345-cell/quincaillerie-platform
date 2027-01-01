package com.quincaillerie.inventory.evenements;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.quincaillerie.inventory.TestcontainersConfiguration;
import com.quincaillerie.inventory.stock.ArticleStock;
import com.quincaillerie.inventory.stock.ArticleStockRepository;
import com.quincaillerie.inventory.stock.ServiceReservation;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Nouvelles tentatives espacées (ADR-0010) : une réservation en échec passager est retentée
 * après le délai de la file « .attente », et le stock n'est réservé qu'une fois.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NouvellesTentativesTests {

    private static final Duration ATTENTE_MAX = Duration.ofSeconds(20);

    @MockitoSpyBean
    private ServiceReservation reservation;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private ArticleStockRepository articles;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void uneReservationEnEchecPassagerEstRetenteEtNeReserveQuUneFois() throws InterruptedException {
        UUID produit = UUID.randomUUID();
        articles.saveAndFlush(new ArticleStock(produit, 10, Instant.now()));
        UUID commande = UUID.randomUUID();
        doThrow(new CannotCreateTransactionException("Base indisponible (simulation)"))
                .doCallRealMethod()
                .when(reservation).traiterCommandeCreee(any(), any());
        String enveloppe = """
                { "eventId": "%s", "type": "commande.creee", "version": 1, "occurredAt": "%s",
                  "correlationId": "tentatives-%s",
                  "data": { "commandeId": "%s", "lignes": [ { "produitId": "%s", "quantite": 3 } ] } }"""
                .formatted(UUID.randomUUID(), Instant.now(), commande, commande, produit);
        assertThat(ContratsEvenements.violations("commande.creee", enveloppe)).isEmpty();
        Instant envoi = Instant.now();

        rabbit.send("commerce.events", "commande.creee", MessageBuilder
                .withBody(enveloppe.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).build());

        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (reserve(produit) == 0 && System.nanoTime() < limite) {
            Thread.sleep(50);
        }
        assertThat(reserve(produit)).isEqualTo(3);
        assertThat(Duration.between(envoi, Instant.now()))
                .isGreaterThanOrEqualTo(Duration.ofMillis(TestcontainersConfiguration.DELAI_ATTENTE_MS));
        verify(reservation, times(2)).traiterCommandeCreee(any(), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE commande_id = ?", Long.class, commande))
                .isEqualTo(1L);
    }

    private int reserve(UUID produit) {
        return jdbc.queryForObject("SELECT quantite_reservee FROM article_stock WHERE produit_id = ?",
                Integer.class, produit);
    }
}

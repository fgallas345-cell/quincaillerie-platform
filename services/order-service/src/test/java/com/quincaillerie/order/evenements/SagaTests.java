package com.quincaillerie.order.evenements;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La saga vue d'order-service (ADR-0008), sur un vrai PostgreSQL et un vrai RabbitMQ : les
 * tests jouent le rôle d'inventory-service et de payment-service en publiant leurs réponses dans
 * commerce.events, puis vérifient le statut de la commande et le message publié en retour.
 *
 * <p>Chaque message envoyé est d'abord vérifié contre son contrat : les tests n'utilisent que des
 * messages que les vrais services ont le droit d'envoyer.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
class SagaTests {

    private static final Duration ATTENTE_MAX = Duration.ofSeconds(15);
    private static final String TELEPHONE = "770000001";
    private static final List<String> FILE_MORTE_LUE = new java.util.ArrayList<>();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void stockReserveDemandeLePaiementDuMontantDeLaCommande() {
        UUID commande = passerCommande("saga-reserve-0001");
        UUID reservation = UUID.randomUUID();

        envoyer("stock.reserve", """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(commande, reservation));

        attendreStatut(commande, "STOCK_RESERVE");
        String demande = unSeulPublie(commande, "paiement.demande");
        assertThat(ContratsEvenements.violations("paiement.demande", demande)).isEmpty();
        // 2 marteaux à 4 500 FCFA, prix lus dans le catalogue à la création.
        assertThat(((Number) JsonPath.read(demande, "$.data.montant")).longValue()).isEqualTo(9_000L);
        assertThat((String) JsonPath.read(demande, "$.data.telephone")).isEqualTo(TELEPHONE);
        // Même correlationId que la commande : on la suit d'un service à l'autre.
        assertThat((String) JsonPath.read(demande, "$.correlationId")).isEqualTo("saga-reserve-0001");
        assertThat(jdbc.queryForObject("SELECT reservation_id FROM commande WHERE id = ?", UUID.class, commande))
                .isEqualTo(reservation);
    }

    @Test
    void stockRefuseAnnuleLaCommandeSansRienPublier() {
        UUID commande = passerCommande("saga-refus-0002");

        envoyer("stock.refuse", """
                { "commandeId": "%s", "produitsManquants": [
                  { "produitId": "%s", "quantiteDemandee": 2, "quantiteDisponible": 0 } ] }"""
                .formatted(commande, CatalogueEnMemoire.MARTEAU));

        attendreStatut(commande, "ANNULEE");
        assertThat(dernierMotif(commande)).isEqualTo("Stock insuffisant");
        // Rien n'a été réservé : ni paiement, ni libération de stock à demander.
        assertThat(publies(commande)).containsExactly("commande.creee");
    }

    @Test
    void r01PaiementReussiConfirmeLaCommande() {
        UUID commande = passerCommande("saga-r01-0003");
        stockReserve(commande);
        UUID paiement = UUID.randomUUID();

        envoyer("paiement.reussi", """
                { "commandeId": "%s", "paiementId": "%s" }""".formatted(commande, paiement));

        attendreStatut(commande, "CONFIRMEE");
        String confirmation = unSeulPublie(commande, "commande.confirmee");
        assertThat(ContratsEvenements.violations("commande.confirmee", confirmation)).isEmpty();
        assertThat(publies(commande)).containsExactly("commande.creee", "paiement.demande", "commande.confirmee");
        // EF-07 : le client voit l'historique daté, dans l'ordre.
        MvcTestResult suivi = mvc.get().uri("/api/v1/commandes/{id}", commande)
                .header("X-Client-Id", client(commande)).exchange();
        assertThat(suivi).hasStatus(HttpStatus.OK);
        List<String> etapes = JsonPath.read(corps(suivi), "$.historique[*].statut");
        assertThat(etapes).containsExactly("EN_ATTENTE", "STOCK_RESERVE", "CONFIRMEE");
        assertThat(jdbc.queryForObject("SELECT paiement_id FROM commande WHERE id = ?", UUID.class, commande))
                .isEqualTo(paiement);
    }

    @Test
    void r02PaiementRefuseAnnuleLaCommandeEtLibereLeStock() {
        UUID commande = passerCommande("saga-r02-0004");
        stockReserve(commande);

        envoyer("paiement.echoue", """
                { "commandeId": "%s", "motif": "Solde insuffisant" }""".formatted(commande));

        attendreStatut(commande, "ANNULEE");
        assertThat(dernierMotif(commande)).isEqualTo("Paiement refusé : Solde insuffisant");
        String annulation = unSeulPublie(commande, "commande.annulee");
        assertThat(ContratsEvenements.violations("commande.annulee", annulation)).isEmpty();
        assertThat((String) JsonPath.read(annulation, "$.data.motif")).isEqualTo("Paiement refusé : Solde insuffisant");
    }

    @Test
    void r04PaiementReussiApresAnnulationDemandeUnRemboursement() {
        UUID commande = passerCommande("saga-r04-0005");
        stockReserve(commande);
        envoyer("paiement.echoue", """
                { "commandeId": "%s", "motif": "Délai dépassé" }""".formatted(commande));
        attendreStatut(commande, "ANNULEE");
        UUID paiementTardif = UUID.randomUUID();

        String eventId = envoyer("paiement.reussi", """
                { "commandeId": "%s", "paiementId": "%s" }""".formatted(commande, paiementTardif));

        String remboursement = attendrePublie(commande, "remboursement.demande");
        assertThat(ContratsEvenements.violations("remboursement.demande", remboursement)).isEmpty();
        assertThat((String) JsonPath.read(remboursement, "$.data.paiementId")).isEqualTo(paiementTardif.toString());
        // La commande reste ANNULEE : aucune transition hors du cycle de vie.
        assertThat(attendreTraite(eventId)).isTrue();
        assertThat(statut(commande)).isEqualTo("ANNULEE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM historique_statut WHERE commande_id = ?",
                Long.class, commande)).isEqualTo(3L);
    }

    @Test
    void r05LeMemeMessageLivreDeuxFoisNAAucunEffetLaDeuxiemeFois() {
        UUID commande = passerCommande("saga-r05-0006");
        UUID eventId = UUID.randomUUID();
        String data = """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(commande, UUID.randomUUID());

        envoyer(eventId, "stock.reserve", data);
        envoyer(eventId, "stock.reserve", data);

        attendreStatut(commande, "STOCK_RESERVE");
        attendreAucunMessageEnAttente();
        assertThat(publies(commande)).containsExactly("commande.creee", "paiement.demande");
    }

    @Test
    void uneReponseQuiNAPlusDeSensDansCeStatutEstIgnoree() {
        UUID commande = passerCommande("saga-ignore-0007");
        stockReserve(commande);

        // stock.refuse avec un autre eventId, après la réservation : la commande ne change pas.
        String eventId = envoyer("stock.refuse", """
                { "commandeId": "%s", "produitsManquants": [
                  { "produitId": "%s", "quantiteDemandee": 2, "quantiteDisponible": 0 } ] }"""
                .formatted(commande, CatalogueEnMemoire.MARTEAU));

        assertThat(attendreTraite(eventId)).isTrue();
        assertThat(statut(commande)).isEqualTo("STOCK_RESERVE");
        assertThat(publies(commande)).containsExactly("commande.creee", "paiement.demande");
    }

    @Test
    void uneReservationArriveeApresLAnnulationEstAussitotLiberee() {
        UUID commande = passerCommande("saga-tardive-0009");
        envoyer("stock.refuse", """
                { "commandeId": "%s", "produitsManquants": [
                  { "produitId": "%s", "quantiteDemandee": 2, "quantiteDisponible": 0 } ] }"""
                .formatted(commande, CatalogueEnMemoire.MARTEAU));
        attendreStatut(commande, "ANNULEE");

        // Cas du lot 4.5 (délai dépassé pendant que le stock répondait) : la commande est déjà
        // annulée quand la réservation arrive. On ne la garde pas : libération demandée.
        envoyer("stock.reserve", """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(commande, UUID.randomUUID()));

        String liberation = attendrePublie(commande, "commande.annulee");
        assertThat(ContratsEvenements.violations("commande.annulee", liberation)).isEmpty();
        assertThat(statut(commande)).isEqualTo("ANNULEE");
        assertThat(publies(commande)).doesNotContain("paiement.demande");
    }

    @Test
    void unSecondPaiementSurUneCommandeDejaPayeeEstRembourse() {
        UUID commande = passerCommande("saga-double-0010");
        stockReserve(commande);
        UUID premier = UUID.randomUUID();
        String data = """
                { "commandeId": "%s", "paiementId": "%s" }""".formatted(commande, premier);
        envoyer("paiement.reussi", data);
        attendreStatut(commande, "CONFIRMEE");

        // Même paiement, autre eventId : rien à faire. Autre paiement : il est rendu.
        String memePaiement = envoyer("paiement.reussi", data);
        UUID second = UUID.randomUUID();
        envoyer("paiement.reussi", """
                { "commandeId": "%s", "paiementId": "%s" }""".formatted(commande, second));

        String remboursement = attendrePublie(commande, "remboursement.demande");
        assertThat(attendreTraite(memePaiement)).isTrue();
        assertThat((String) JsonPath.read(remboursement, "$.data.paiementId")).isEqualTo(second.toString());
        assertThat(statut(commande)).isEqualTo("CONFIRMEE");
        assertThat(jdbc.queryForObject("SELECT paiement_id FROM commande WHERE id = ?", UUID.class, commande))
                .isEqualTo(premier);
    }

    @Test
    void uneCommandeInconnueVaDansLaFileMorte() {
        UUID inconnue = UUID.randomUUID();

        envoyer("stock.reserve", """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(inconnue, UUID.randomUUID()));

        assertThat(attendreFileMorte(inconnue.toString())).isNotNull();
    }

    @Test
    void unMessageIllisibleVaDansLaFileMorteSansBloquerLesAutres() {
        String marqueur = "illisible-" + UUID.randomUUID();
        rabbit.send("commerce.events", "stock.reserve", json("pas du JSON " + marqueur));
        UUID commande = passerCommande("saga-illisible-0008");

        stockReserve(commande);

        assertThat(attendreFileMorte(marqueur)).isNotNull();
        assertThat(statut(commande)).isEqualTo("STOCK_RESERVE");
    }

    // ---------- Outils ----------

    private UUID passerCommande(String correlationId) {
        MvcTestResult reponse = mvc.post().uri("/api/v1/commandes")
                .header("X-Client-Id", "client-" + correlationId)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "telephone": "%s",
                          "lignes": [ { "produitId": "%s", "quantite": 2 } ] }
                        """.formatted(TELEPHONE, CatalogueEnMemoire.MARTEAU))
                .exchange();
        assertThat(reponse).hasStatus(HttpStatus.ACCEPTED);
        return UUID.fromString(JsonPath.read(corps(reponse), "$.id"));
    }

    private void stockReserve(UUID commande) {
        envoyer("stock.reserve", """
                { "commandeId": "%s", "reservationId": "%s" }""".formatted(commande, UUID.randomUUID()));
        attendreStatut(commande, "STOCK_RESERVE");
    }

    private String envoyer(String type, String data) {
        UUID eventId = UUID.randomUUID();
        envoyer(eventId, type, data);
        return eventId.toString();
    }

    /**
     * Publie l'événement dans commerce.events, comme le ferait son vrai producteur : avec le
     * correlationId de la commande, recopié depuis son commande.creee (c'est ce que font
     * inventory-service et payment-service).
     */
    private void envoyer(UUID eventId, String type, String data) {
        String commandeId = JsonPath.read(data, "$.commandeId");
        List<String> correlation = jdbc.queryForList("""
                SELECT contenu->>'correlationId' FROM outbox
                WHERE type = 'commande.creee' AND contenu->'data'->>'commandeId' = ?
                """, String.class, commandeId);
        String enveloppe = """
                { "eventId": "%s", "type": "%s", "version": 1, "occurredAt": "%s",
                  "correlationId": "%s", "data": %s }"""
                .formatted(eventId, type, Instant.now(),
                        correlation.isEmpty() ? "saga-tests-commande-inconnue" : correlation.getFirst(), data);
        assertThat(ContratsEvenements.violations(type, enveloppe)).as("message de test conforme").isEmpty();
        rabbit.send("commerce.events", type, json(enveloppe));
    }

    private static Message json(String texte) {
        return MessageBuilder.withBody(texte.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).build();
    }

    private String statut(UUID commande) {
        return jdbc.queryForObject("SELECT statut FROM commande WHERE id = ?", String.class, commande);
    }

    private String client(UUID commande) {
        return jdbc.queryForObject("SELECT client_id FROM commande WHERE id = ?", String.class, commande);
    }

    private String dernierMotif(UUID commande) {
        return jdbc.queryForObject("""
                SELECT motif FROM historique_statut WHERE commande_id = ? ORDER BY survenu_le DESC LIMIT 1
                """, String.class, commande);
    }

    /** Les types publiés pour cette commande (outbox), dans l'ordre d'écriture. */
    private List<String> publies(UUID commande) {
        return jdbc.queryForList("SELECT type FROM outbox WHERE contenu->'data'->>'commandeId' = ? ORDER BY numero",
                String.class, commande.toString());
    }

    private String unSeulPublie(UUID commande, String type) {
        List<String> messages = jdbc.queryForList("""
                SELECT contenu::text FROM outbox WHERE type = ? AND contenu->'data'->>'commandeId' = ?
                """, String.class, type, commande.toString());
        assertThat(messages).as(type).hasSize(1);
        return messages.getFirst();
    }

    private void attendreStatut(UUID commande, String attendu) {
        attendre(() -> attendu.equals(statut(commande)), "statut " + attendu + " pour " + commande);
    }

    private String attendrePublie(UUID commande, String type) {
        attendre(() -> publies(commande).contains(type), type + " pour " + commande);
        return unSeulPublie(commande, type);
    }

    private boolean attendreTraite(String eventId) {
        attendre(() -> jdbc.queryForObject("SELECT count(*) FROM evenement_traite WHERE event_id = ?::uuid",
                Long.class, eventId) == 1L, "événement " + eventId + " traité");
        return true;
    }

    /** La file d'order-service est vide et aucun message n'est en cours de traitement. */
    private void attendreAucunMessageEnAttente() {
        attendre(() -> {
            var file = rabbit.execute(canal -> canal.queueDeclarePassive(TestcontainersConfiguration.FILE_ORDER));
            return file != null && file.getMessageCount() == 0;
        }, "file order-service.evenements vide");
        // Laisse au dernier message reçu le temps de finir sa transaction.
        pause(500);
    }

    /**
     * Cherche un message de la file morte. Lire un message le retire de la file : tout ce qui est
     * lu est donc gardé dans FILE_MORTE_LUE, pour qu'un test retrouve le sien même si un autre
     * test l'a lu avant lui.
     */
    private String attendreFileMorte(String contenu) {
        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (System.nanoTime() < limite) {
            synchronized (FILE_MORTE_LUE) {
                for (String lu : FILE_MORTE_LUE) {
                    if (lu.contains(contenu)) {
                        return lu;
                    }
                }
                Message message = rabbit.receive(TestcontainersConfiguration.FILE_MORTE, 1_000);
                if (message != null) {
                    FILE_MORTE_LUE.add(new String(message.getBody(), StandardCharsets.UTF_8));
                }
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
            pause(100);
        }
        throw new AssertionError("Attendu en " + ATTENTE_MAX + " : " + description);
    }

    private static void pause(long millisecondes) {
        try {
            Thread.sleep(millisecondes);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String corps(MvcTestResult reponse) {
        try {
            return reponse.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

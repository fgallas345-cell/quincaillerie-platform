package com.quincaillerie.inventory.stock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.inventory.TestcontainersConfiguration;
import com.quincaillerie.inventory.evenements.ContratsEvenements;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * inventory-service de bout en bout : de vrais messages commande.creee dans la vraie file, sur
 * un vrai PostgreSQL ; on lit ses réponses (stock.reserve, stock.refuse) dans une file de test.
 *
 * <p>Chaque test utilise ses propres produits et commandes (identifiants tirés au hasard) : les
 * tests ne se gênent pas, même si leurs messages se croisent dans les mêmes files.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReservationTests {

    private static final Duration ATTENTE_MAX = Duration.ofSeconds(20);

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private ArticleStockRepository articles;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper json;

    @Test
    void stockSuffisantReserveToutEtRepondStockReserveConformeAuContrat() {
        UUID marteau = creerStock(10);
        UUID ciment = creerStock(5);
        UUID commande = UUID.randomUUID();

        publier(UUID.randomUUID(), commande, Map.of(marteau, 2, ciment, 5));

        String reponse = attendreReponse(commande);
        assertThat(ContratsEvenements.violations("stock.reserve", reponse)).isEmpty();
        assertThat((String) JsonPath.read(reponse, "$.type")).isEqualTo("stock.reserve");
        assertThat((String) JsonPath.read(reponse, "$.correlationId")).isEqualTo("suivi-" + commande);
        assertThat(reserve(marteau)).isEqualTo(2);
        assertThat(reserve(ciment)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT statut FROM reservation WHERE commande_id = ?", String.class, commande))
                .isEqualTo("ACTIVE");
    }

    @Test
    void unSeulProduitManquantEtRienNEstReserveToutOuRien() {
        UUID marteau = creerStock(10);
        UUID brouette = creerStock(1);
        UUID commande = UUID.randomUUID();

        publier(UUID.randomUUID(), commande, Map.of(marteau, 2, brouette, 3));

        String reponse = attendreReponse(commande);
        assertThat(ContratsEvenements.violations("stock.refuse", reponse)).isEmpty();
        assertThat((String) JsonPath.read(reponse, "$.type")).isEqualTo("stock.refuse");
        // Seule la brouette manque, avec ce qui était demandé et ce qui restait.
        List<String> manquants = JsonPath.read(reponse, "$.data.produitsManquants[*].produitId");
        assertThat(manquants).containsExactly(brouette.toString());
        assertThat((Integer) JsonPath.read(reponse, "$.data.produitsManquants[0].quantiteDemandee")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(reponse, "$.data.produitsManquants[0].quantiteDisponible")).isEqualTo(1);
        // EF-05 : le marteau, pourtant disponible, n'est PAS réservé.
        assertThat(reserve(marteau)).isZero();
        assertThat(reserve(brouette)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE commande_id = ?", Long.class, commande))
                .isZero();
    }

    @Test
    void unProduitSansStockEstManquantAvecZeroDisponible() {
        UUID inconnu = UUID.randomUUID();
        UUID commande = UUID.randomUUID();

        publier(UUID.randomUUID(), commande, Map.of(inconnu, 1));

        String reponse = attendreReponse(commande);
        assertThat((Integer) JsonPath.read(reponse, "$.data.produitsManquants[0].quantiteDisponible")).isZero();
    }

    @Test
    void r05LeMemeMessageLivreDeuxFoisNeReserveQuUneFois() {
        UUID marteau = creerStock(10);
        UUID commande = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        publier(eventId, commande, Map.of(marteau, 3));
        publier(eventId, commande, Map.of(marteau, 3));

        attendreReponse(commande);
        // Aucune seconde réponse pour cette commande, même en attendant.
        assertThat(reponsesPendant(commande, Duration.ofSeconds(3))).isEmpty();
        assertThat(reserve(marteau)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evenement_traite WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(1);
    }

    @Test
    void r09DeuxClientsSurLeDernierArticleUneSeuleReservation() {
        UUID dernier = creerStock(1);
        UUID commandeA = UUID.randomUUID();
        UUID commandeB = UUID.randomUUID();

        // Publiés coup sur coup : avec 4 consommateurs en parallèle, ils se disputent l'article.
        publier(UUID.randomUUID(), commandeA, Map.of(dernier, 1));
        publier(UUID.randomUUID(), commandeB, Map.of(dernier, 1));

        List<String> types = List.of(
                JsonPath.read(attendreReponse(commandeA), "$.type"),
                JsonPath.read(attendreReponse(commandeB), "$.type"));
        assertThat(types).containsExactlyInAnyOrder("stock.reserve", "stock.refuse");
        assertThat(reserve(dernier)).isEqualTo(1);
    }

    @Test
    void lExempleOfficielDuContratEstTraite() throws IOException {
        // Vérification côté consommateur : le message d'exemple de contracts/ est compris.
        String exemple = Files.readString(Path.of("..", "..", "contracts", "evenements", "exemples", "commande.creee.v1.json"));
        UUID produit = UUID.fromString(JsonPath.read(exemple, "$.data.lignes[0].produitId"));
        UUID commande = UUID.fromString(JsonPath.read(exemple, "$.data.commandeId"));
        articles.saveAndFlush(new ArticleStock(produit, 100, Instant.now()));

        rabbit.send("commerce.events", "commande.creee", message(exemple));

        assertThat((String) JsonPath.read(attendreReponse(commande), "$.type")).isEqualTo("stock.reserve");
    }

    @Test
    void unMessageIllisibleVaDansLaFileMorteSansBloquerLesAutres() {
        long avant = messagesDansLaFileMorte();

        rabbit.send("commerce.events", "commande.creee", message("ceci n'est pas du JSON"));
        UUID marteau = creerStock(10);
        UUID commande = UUID.randomUUID();
        publier(UUID.randomUUID(), commande, Map.of(marteau, 1));

        // Le message suivant est traité normalement...
        assertThat((String) JsonPath.read(attendreReponse(commande), "$.type")).isEqualTo("stock.reserve");
        // ... et le message illisible attend dans la file morte, sans nouvelle tentative.
        assertThat(messagesDansLaFileMorte()).isEqualTo(avant + 1);
    }

    // ---------- Outils ----------

    private UUID creerStock(int quantite) {
        UUID produit = UUID.randomUUID();
        articles.saveAndFlush(new ArticleStock(produit, quantite, Instant.now()));
        return produit;
    }

    private int reserve(UUID produit) {
        return jdbc.queryForObject("SELECT quantite_reservee FROM article_stock WHERE produit_id = ?",
                Integer.class, produit);
    }

    private void publier(UUID eventId, UUID commande, Map<UUID, Integer> lignes) {
        var enveloppe = Map.of(
                "eventId", eventId.toString(),
                "type", "commande.creee",
                "version", 1,
                "occurredAt", "2027-01-15T10:32:00Z",
                "correlationId", "suivi-" + commande,
                "data", Map.of(
                        "commandeId", commande.toString(),
                        "lignes", lignes.entrySet().stream()
                                .map(l -> Map.of("produitId", l.getKey().toString(), "quantite", l.getValue()))
                                .toList()));
        String texte = json.writeValueAsString(enveloppe);
        assertThat(ContratsEvenements.violations("commande.creee", texte)).isEmpty();
        rabbit.send("commerce.events", "commande.creee", message(texte));
    }

    private static Message message(String texte) {
        return MessageBuilder.withBody(texte.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).build();
    }

    /** Lit les réponses jusqu'à celle de cette commande ; les autres sont lues et ignorées. */
    private String attendreReponse(UUID commande) {
        List<String> trouvees = reponsesPendant(commande, ATTENTE_MAX, true);
        if (trouvees.isEmpty()) {
            throw new AssertionError("Aucune réponse pour la commande " + commande + " en " + ATTENTE_MAX);
        }
        return trouvees.getFirst();
    }

    private List<String> reponsesPendant(UUID commande, Duration duree) {
        return reponsesPendant(commande, duree, false);
    }

    private List<String> reponsesPendant(UUID commande, Duration duree, boolean premiereSeulement) {
        var trouvees = new ArrayList<String>();
        long limite = System.nanoTime() + duree.toNanos();
        while (System.nanoTime() < limite) {
            Message recu = rabbit.receive(TestcontainersConfiguration.FILE_REPONSES, 500);
            if (recu != null) {
                String texte = new String(recu.getBody(), StandardCharsets.UTF_8);
                if (texte.contains(commande.toString())) {
                    trouvees.add(texte);
                    if (premiereSeulement) {
                        return trouvees;
                    }
                }
            }
        }
        return trouvees;
    }

    private long messagesDansLaFileMorte() {
        long limite = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        long compte = 0;
        // La file morte se remplit de façon asynchrone : on attend un peu qu'elle se stabilise.
        while (System.nanoTime() < limite) {
            var infos = rabbit.execute(canal -> canal.queueDeclarePassive(TestcontainersConfiguration.FILE_MORTE));
            compte = infos.getMessageCount();
            if (compte > 0) {
                return compte;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return compte;
            }
        }
        return compte;
    }
}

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
    private static final List<String> REPONSES_LUES = new ArrayList<>();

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
        // Une seule réponse en tout pour cette commande, même en attendant.
        assertThat(reponsesPendant(commande, Duration.ofSeconds(3))).hasSize(1);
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

    @Test
    void r01CommandeConfirmeeLeStockDiminueUneSeuleFois() {
        UUID marteau = creerStock(10);
        UUID commande = reserverPour(marteau, 3);
        UUID eventId = UUID.randomUUID();

        // Le même commande.confirmee livré deux fois, puis un doublon avec un autre eventId.
        publierFin(eventId, "commande.confirmee", commande);
        publierFin(eventId, "commande.confirmee", commande);
        UUID autre = UUID.randomUUID();
        publierFin(autre, "commande.confirmee", commande);

        attendreTraite(autre);
        assertThat(physique(marteau)).isEqualTo(7);
        assertThat(reserve(marteau)).isZero();
        assertThat(statutReservation(commande)).isEqualTo("CONFIRMEE");
        // EF-10 : la vente est tracée, une seule fois, avec la commande.
        var ventes = jdbc.queryForList("""
                SELECT variation, physique_apres, auteur, commande_id FROM mouvement_stock
                WHERE produit_id = ? AND type = 'VENTE'""", marteau);
        assertThat(ventes).hasSize(1);
        assertThat(ventes.getFirst()).containsEntry("variation", -3).containsEntry("physique_apres", 7)
                .containsEntry("auteur", "inventory-service").containsEntry("commande_id", commande);
    }

    @Test
    void r02CommandeAnnuleeToutLeStockEstLibere() {
        UUID marteau = creerStock(10);
        UUID ciment = creerStock(5);
        UUID commande = UUID.randomUUID();
        publier(UUID.randomUUID(), commande, Map.of(marteau, 3, ciment, 5));
        assertThat(attendreReponse(commande)).contains("stock.reserve");
        UUID eventId = UUID.randomUUID();

        publierFin(eventId, "commande.annulee", commande);

        attendreTraite(eventId);
        assertThat(reserve(marteau)).isZero();
        assertThat(reserve(ciment)).isZero();
        assertThat(physique(marteau)).isEqualTo(10);
        assertThat(physique(ciment)).isEqualTo(5);
        assertThat(statutReservation(commande)).isEqualTo("LIBEREE");
    }

    @Test
    void uneReservationLibereeNePeutPlusEtreConfirmee() {
        UUID marteau = creerStock(10);
        UUID commande = reserverPour(marteau, 3);
        UUID annulation = UUID.randomUUID();
        publierFin(annulation, "commande.annulee", commande);
        attendreTraite(annulation);

        UUID confirmation = UUID.randomUUID();
        publierFin(confirmation, "commande.confirmee", commande);

        attendreTraite(confirmation);
        assertThat(physique(marteau)).isEqualTo(10);
        assertThat(statutReservation(commande)).isEqualTo("LIBEREE");
    }

    @Test
    void uneAnnulationSansReservationNeFaitRienEtNeVaPasEnFileMorte() {
        long avant = messagesDansLaFileMorte();
        UUID eventId = UUID.randomUUID();

        // Cas normal : stock refusé, donc rien de réservé, puis commande annulée.
        publierFin(eventId, "commande.annulee", UUID.randomUUID());

        attendreTraite(eventId);
        assertThat(messagesDansLaFileMorte()).isEqualTo(avant);
    }

    @Test
    void uneAnnulationArriveeAvantLaCommandeEmpecheLaReservation() {
        UUID marteau = creerStock(10);
        UUID commande = UUID.randomUUID();
        UUID annulation = UUID.randomUUID();

        // Ordre non garanti (ADR-0008) : l'annulation arrive d'abord...
        publierFin(annulation, "commande.annulee", commande);
        attendreTraite(annulation);
        UUID creation = UUID.randomUUID();
        // ... puis la commande.
        publier(creation, commande, Map.of(marteau, 3));

        attendreTraite(creation);
        assertThat(reserve(marteau)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reservation WHERE commande_id = ?", Long.class, commande))
                .isZero();
        // Aucune réponse : order-service a déjà annulé la commande.
        assertThat(reponsesPendant(commande, Duration.ofSeconds(2))).isEmpty();
    }

    // ---------- produit.cree (catalog-service) ----------

    @Test
    void unNouveauProduitRecoitSaLigneDeStockAZeroUneSeuleFois() throws IOException {
        // L'exemple officiel du contrat, avec un produit et un eventId neufs : le produit …0001 de
        // l'exemple sert aussi à un autre test, qui doit pouvoir le créer lui-même.
        String exemple = Files.readString(Path.of("..", "..", "contracts", "evenements", "exemples", "produit.cree.v1.json"));
        UUID produit = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String message = exemple.replace(JsonPath.read(exemple, "$.data.produitId"), produit.toString())
                .replace(JsonPath.read(exemple, "$.eventId"), eventId.toString());
        assertThat(ContratsEvenements.violations("produit.cree", message)).isEmpty();

        rabbit.send("commerce.events", "produit.cree", message(message));
        rabbit.send("commerce.events", "produit.cree", message(message));

        attendreTraite(eventId);
        var article = articles.findById(produit).orElseThrow();
        assertThat(article.getQuantitePhysique()).isZero();
        assertThat(article.getQuantiteReservee()).isZero();
        assertThat(article.getSeuilAlerte()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evenement_traite WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(1L);
    }

    @Test
    void unProduitQuiADejaDuStockNEstPasRemisAZero() {
        UUID produit = creerStock(25);
        UUID eventId = UUID.randomUUID();
        String message = json.writeValueAsString(Map.of(
                "eventId", eventId.toString(), "type", "produit.cree", "version", 1,
                "occurredAt", "2027-01-15T10:32:00Z", "correlationId", "suivi-produit-" + produit,
                "data", Map.of("produitId", produit.toString(), "reference", "DEMO-EXISTANT")));
        assertThat(ContratsEvenements.violations("produit.cree", message)).isEmpty();

        rabbit.send("commerce.events", "produit.cree", message(message));

        attendreTraite(eventId);
        assertThat(physique(produit)).isEqualTo(25);
    }

    // ---------- Outils ----------

    private UUID reserverPour(UUID produit, int quantite) {
        UUID commande = UUID.randomUUID();
        publier(UUID.randomUUID(), commande, Map.of(produit, quantite));
        assertThat(attendreReponse(commande)).contains("stock.reserve");
        assertThat(reserve(produit)).isEqualTo(quantite);
        return commande;
    }

    /** Publie commande.confirmee ou commande.annulee, vérifié contre son contrat. */
    private void publierFin(UUID eventId, String type, UUID commande) {
        var data = type.equals("commande.annulee")
                ? Map.of("commandeId", commande.toString(), "motif", "Paiement refusé : test")
                : Map.of("commandeId", commande.toString());
        String texte = json.writeValueAsString(Map.of(
                "eventId", eventId.toString(),
                "type", type,
                "version", 1,
                "occurredAt", "2027-01-15T10:33:00Z",
                "correlationId", "suivi-" + commande,
                "data", data));
        assertThat(ContratsEvenements.violations(type, texte)).isEmpty();
        rabbit.send("commerce.events", type, message(texte));
    }

    private void attendreTraite(UUID eventId) {
        long limite = System.nanoTime() + ATTENTE_MAX.toNanos();
        while (System.nanoTime() < limite) {
            if (jdbc.queryForObject("SELECT count(*) FROM evenement_traite WHERE event_id = ?",
                    Long.class, eventId) == 1L) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("Événement " + eventId + " non traité en " + ATTENTE_MAX);
    }

    private int physique(UUID produit) {
        return jdbc.queryForObject("SELECT quantite_physique FROM article_stock WHERE produit_id = ?",
                Integer.class, produit);
    }

    private String statutReservation(UUID commande) {
        return jdbc.queryForObject("SELECT statut FROM reservation WHERE commande_id = ?", String.class, commande);
    }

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

    /**
     * Lire un message le retire de la file : toute réponse lue est gardée dans REPONSES_LUES, pour
     * qu'un autre appel (ou un autre test) retrouve la sienne. Sans cela, attendre la réponse de la
     * commande A détruirait celle de B si elle arrivait avant (cause d'un échec de R-09).
     */
    private List<String> reponsesPendant(UUID commande, Duration duree, boolean premiereSeulement) {
        long limite = System.nanoTime() + duree.toNanos();
        while (System.nanoTime() < limite) {
            if (premiereSeulement && !reponsesLues(commande).isEmpty()) {
                return reponsesLues(commande);
            }
            Message recu = rabbit.receive(TestcontainersConfiguration.FILE_REPONSES, 500);
            if (recu != null) {
                synchronized (REPONSES_LUES) {
                    REPONSES_LUES.add(new String(recu.getBody(), StandardCharsets.UTF_8));
                }
            }
        }
        return reponsesLues(commande);
    }

    private static List<String> reponsesLues(UUID commande) {
        synchronized (REPONSES_LUES) {
            return REPONSES_LUES.stream().filter(texte -> texte.contains(commande.toString())).toList();
        }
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

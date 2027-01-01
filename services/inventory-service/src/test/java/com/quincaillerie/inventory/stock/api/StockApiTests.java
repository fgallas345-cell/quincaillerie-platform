package com.quincaillerie.inventory.stock.api;

import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.inventory.TestcontainersConfiguration;
import com.quincaillerie.inventory.stock.ArticleStock;
import com.quincaillerie.inventory.stock.ArticleStockRepository;
import org.junit.jupiter.api.Test;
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
 * L'API du stock (EF-10, EF-14), de la requête HTTP à la base, sur un vrai PostgreSQL.
 * Chaque test crée ses propres articles : les tests ne se gênent pas.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StockApiTests {

    private static final String GERANT = "gerant-awa";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private ArticleStockRepository articles;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void leGerantAjusteLeStockEtLeMouvementGardeAuteurDateEtMotif() {
        UUID produit = creerStock(10);

        MvcTestResult reponse = ajuster(produit, 20, "Réception fournisseur, bon n° 1542");

        assertThat(reponse).hasStatus(HttpStatus.CREATED);
        String corps = corps(reponse);
        assertThat((Integer) JsonPath.read(corps, "$.article.quantitePhysique")).isEqualTo(30);
        assertThat((String) JsonPath.read(corps, "$.mouvements[0].type")).isEqualTo("AJUSTEMENT");
        assertThat((Integer) JsonPath.read(corps, "$.mouvements[0].variation")).isEqualTo(20);
        assertThat((Integer) JsonPath.read(corps, "$.mouvements[0].physiqueApres")).isEqualTo(30);
        assertThat((String) JsonPath.read(corps, "$.mouvements[0].motif")).isEqualTo("Réception fournisseur, bon n° 1542");
        assertThat((String) JsonPath.read(corps, "$.mouvements[0].auteur")).isEqualTo(GERANT);
        assertThat(Instant.parse(JsonPath.read(corps, "$.mouvements[0].survenuLe"))).isBefore(Instant.now().plusSeconds(1));
    }

    @Test
    void lHistoriqueEstDuPlusRecentAuPlusAncien() {
        UUID produit = creerStock(10);
        ajuster(produit, 5, "Réception");
        ajuster(produit, -2, "Casse en rayon");

        MvcTestResult reponse = gerant(mvc.get().uri("/api/v1/stocks/{id}", produit)).exchange();

        assertThat(reponse).hasStatus(HttpStatus.OK);
        List<Integer> variations = JsonPath.read(corps(reponse), "$.mouvements[*].variation");
        assertThat(variations).containsExactly(-2, 5);
        assertThat((Integer) JsonPath.read(corps(reponse), "$.article.quantitePhysique")).isEqualTo(13);
    }

    @Test
    void leStockNePeutPasPasserSousLaQuantiteReservee409() {
        UUID produit = creerStock(10);
        jdbc.update("UPDATE article_stock SET quantite_reservee = 4 WHERE produit_id = ?", produit);

        MvcTestResult reponse = ajuster(produit, -7, "Casse");

        assertThat(reponse).hasStatus(HttpStatus.CONFLICT);
        assertThat((String) JsonPath.read(corps(reponse), "$.type"))
                .isEqualTo("https://api.quincaillerie.example/problemes/stock-insuffisant");
        assertThat((Integer) JsonPath.read(corps(reponse), "$.quantiteReservee")).isEqualTo(4);
        assertThat(physique(produit)).isEqualTo(10);
        assertThat(mouvements(produit)).isZero();
    }

    @Test
    void uneVariationNulleOuUnMotifVideSontRefuses400() {
        UUID produit = creerStock(10);

        MvcTestResult nulle = ajuster(produit, 0, "Inventaire");
        MvcTestResult sansMotif = ajuster(produit, 3, "  ");

        assertThat(nulle).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(corps(nulle)).contains("la variation ne peut pas être nulle");
        assertThat(sansMotif).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat((String) JsonPath.read(corps(sansMotif), "$.erreurs[0].champ")).isEqualTo("motif");
        assertThat(mouvements(produit)).isZero();
    }

    @Test
    void unProduitSansStockRepond404() {
        assertThat(ajuster(UUID.randomUUID(), 5, "Réception")).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void sansIdentiteOnRecoit401AvantMemeLaValidationEtUnClientRecoit403() {
        UUID produit = creerStock(10);

        // Corps invalide ET appelant anonyme : 401, pas 400 (rien n'est révélé des règles).
        MvcTestResult anonyme = mvc.post().uri("/api/v1/stocks/{id}/mouvements", produit)
                .contentType(MediaType.APPLICATION_JSON).content("{}").exchange();
        MvcTestResult client = mvc.get().uri("/api/v1/stocks")
                .header("X-Role", "CLIENT").header("X-Utilisateur-Id", "client-1").exchange();

        assertThat(anonyme).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(corps(anonyme)).contains("non-authentifie");
        assertThat(client).hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void ef14LesArticlesSousLeurSeuilSontListes() {
        UUID bas = creerStock(3);
        UUID correct = creerStock(50);
        assertThat(seuil(bas, 5)).hasStatus(HttpStatus.OK);
        assertThat(seuil(correct, 5)).hasStatus(HttpStatus.OK);

        MvcTestResult alertes = gerant(mvc.get().uri("/api/v1/stocks?sousSeuil=true&taille=200")).exchange();

        List<String> produits = JsonPath.read(corps(alertes), "$.contenu[*].produitId");
        assertThat(produits).contains(bas.toString()).doesNotContain(correct.toString());
        List<Boolean> drapeaux = JsonPath.read(corps(alertes), "$.contenu[*].sousLeSeuil");
        assertThat(drapeaux).containsOnly(true);
    }

    @Test
    void unCorpsQuiNEstPasEnUtf8EstRefuseAvecUnMessageClair() {
        UUID produit = creerStock(10);
        // « é » encodé en Windows-1252 (un seul octet 0xE9) : ce que curl ou PowerShell envoient
        // sous Windows quand l'encodage n'est pas précisé.
        byte[] corpsWindows = "{ \"variation\": 5, \"motif\": \"R\u00e9ception\" }"
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);

        MvcTestResult reponse = gerant(mvc.post().uri("/api/v1/stocks/{id}/mouvements", produit))
                .contentType(MediaType.APPLICATION_JSON).content(corpsWindows).exchange();

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat((String) JsonPath.read(corps(reponse), "$.type"))
                .isEqualTo("https://api.quincaillerie.example/problemes/donnees-invalides");
        assertThat((String) JsonPath.read(corps(reponse), "$.detail")).contains("UTF-8");
        assertThat(mouvements(produit)).isZero();
    }

    @Test
    void laDocumentationOpenApiDecritLesRoutesDuStock() {
        MvcTestResult reponse = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(reponse).hasStatus(HttpStatus.OK);
        assertThat(corps(reponse)).contains("/api/v1/stocks/{produitId}/mouvements").doesNotContain("/actuator");
    }

    // ---------- Outils ----------

    private UUID creerStock(int quantite) {
        UUID produit = UUID.randomUUID();
        articles.saveAndFlush(new ArticleStock(produit, quantite, Instant.now()));
        return produit;
    }

    private MvcTestResult ajuster(UUID produit, int variation, String motif) {
        return gerant(mvc.post().uri("/api/v1/stocks/{id}/mouvements", produit))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "variation": %d, "motif": "%s" }""".formatted(variation, motif))
                .exchange();
    }

    private MvcTestResult seuil(UUID produit, int seuil) {
        return gerant(mvc.patch().uri("/api/v1/stocks/{id}", produit))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{ \"seuilAlerte\": %d }".formatted(seuil))
                .exchange();
    }

    private static MockMvcTester.MockMvcRequestBuilder gerant(MockMvcTester.MockMvcRequestBuilder requete) {
        return requete.header("X-Role", "GERANT").header("X-Utilisateur-Id", GERANT);
    }

    private int physique(UUID produit) {
        return jdbc.queryForObject("SELECT quantite_physique FROM article_stock WHERE produit_id = ?",
                Integer.class, produit);
    }

    private long mouvements(UUID produit) {
        return jdbc.queryForObject("SELECT count(*) FROM mouvement_stock WHERE produit_id = ?", Long.class, produit);
    }

    private static String corps(MvcTestResult reponse) {
        try {
            return reponse.getResponse().getContentAsString();
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

package com.quincaillerie.order.commande.api;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import com.jayway.jsonpath.JsonPath;
import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests de l'API des commandes, de la requête HTTP jusqu'à un vrai PostgreSQL.
 *
 * <p>Chaque test utilise un client au nom unique : les tests ne se voient pas entre eux,
 * sans avoir à vider la base, et peuvent s'exécuter dans n'importe quel ordre.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
class CommandeApiTests {

    private static final String URL = "/api/v1/commandes";

    private static final String CORPS_VALIDE = """
            { "telephone": "770000001",
              "lignes": [ { "produitId": "%s", "quantite": 2 },
                          { "produitId": "%s", "quantite": 1 } ] }
            """.formatted(CatalogueEnMemoire.MARTEAU, CatalogueEnMemoire.SAC_CIMENT);

    @Autowired
    private MockMvcTester mvc;

    private String client;

    @BeforeEach
    void nouveauClient() {
        client = "client-" + UUID.randomUUID();
    }

    // ---------- Passer une commande ----------

    @Test
    void passerRepond202AvecLAdresseDeLaCommandeEnAttente() {
        MvcTestResult reponse = passer(client, nouvelleCle(), CORPS_VALIDE);

        assertThat(reponse).hasStatus(HttpStatus.ACCEPTED);
        String id = JsonPath.read(corps(reponse), "$.id");
        assertThat(reponse).headers()
                .hasValue("Location", "http://localhost" + URL + "/" + id)
                .hasValue(CommandeController.EN_TETE_REJOUEE, "false");
        assertThat(reponse).bodyJson().extractingPath("$.statut").isEqualTo("EN_ATTENTE");
        assertThat(reponse).bodyJson().extractingPath("$.historique[0].statut").isEqualTo("EN_ATTENTE");
    }

    @Test
    void lePrixVientDuCatalogueMemeSiLeClientEnEnvoieUn() {
        String corpsAvecFauxPrix = """
                { "telephone": "770000001",
                  "lignes": [ { "produitId": "%s", "quantite": 2, "prixUnitaire": 1 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU);

        MvcTestResult reponse = passer(client, nouvelleCle(), corpsAvecFauxPrix);

        assertThat(reponse).hasStatus(HttpStatus.ACCEPTED);
        assertThat(reponse).bodyJson().extractingPath("$.lignes[0].prixUnitaire").isEqualTo(4_500);
        assertThat(reponse).bodyJson().extractingPath("$.lignes[0].nomProduit").isEqualTo("Marteau de charpentier 500 g");
        assertThat(reponse).bodyJson().extractingPath("$.montantTotal").isEqualTo(9_000);
    }

    @Test
    void laMemeCleAvecLeMemeCorpsRenvoieLaMemeCommandeSansEnCreerUneAutre() {
        String cle = nouvelleCle();

        MvcTestResult premiere = passer(client, cle, CORPS_VALIDE);
        MvcTestResult seconde = passer(client, cle, CORPS_VALIDE);

        assertThat(seconde).hasStatus(HttpStatus.ACCEPTED);
        assertThat(seconde).headers().hasValue(CommandeController.EN_TETE_REJOUEE, "true");
        assertThat((String) JsonPath.read(corps(seconde), "$.id")).isEqualTo(JsonPath.read(corps(premiere), "$.id"));
        assertThat(lister(client, 0, 20)).bodyJson().extractingPath("$.totalElements").isEqualTo(1);
    }

    @Test
    void deuxRequetesSimultaneesAvecLaMemeCleNeCreentQuUneCommande() {
        String cle = nouvelleCle();
        var depart = new CountDownLatch(1);

        // Simule un double clic : deux requêtes lâchées au même instant.
        List<CompletableFuture<MvcTestResult>> requetes = List.of(
                CompletableFuture.supplyAsync(() -> attendrePuisPasser(depart, cle)),
                CompletableFuture.supplyAsync(() -> attendrePuisPasser(depart, cle)));
        depart.countDown();
        List<MvcTestResult> reponses = requetes.stream().map(CompletableFuture::join).toList();

        assertThat(reponses).allSatisfy(reponse -> assertThat(reponse).hasStatus(HttpStatus.ACCEPTED));
        assertThat(reponses.stream().map(reponse -> (String) JsonPath.read(corps(reponse), "$.id")).distinct())
                .hasSize(1);
        assertThat(lister(client, 0, 20)).bodyJson().extractingPath("$.totalElements").isEqualTo(1);
    }

    @Test
    void laMemeCleAvecUnAutreCorpsEstRefuseeEn409() {
        String cle = nouvelleCle();
        passer(client, cle, CORPS_VALIDE);

        String autreCorps = CORPS_VALIDE.replace("\"quantite\": 2", "\"quantite\": 5");
        MvcTestResult reponse = passer(client, cle, autreCorps);

        assertThat(reponse).hasStatus(HttpStatus.CONFLICT);
        assertThat(reponse).bodyJson().extractingPath("$.title").isEqualTo("Clé d'idempotence réutilisée");
    }

    @Test
    void sansIdempotencyKeyLaRequeteEstRefuseeEn400() {
        MvcTestResult reponse = mvc.post().uri(URL)
                .header("X-Client-Id", client)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CORPS_VALIDE)
                .exchange();

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reponse).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void sansClientIdentifieLaRequeteEstRefuseeEn401() {
        MvcTestResult reponse = mvc.post().uri(URL)
                .header("Idempotency-Key", nouvelleCle())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CORPS_VALIDE)
                .exchange();

        assertThat(reponse).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(reponse).bodyJson().extractingPath("$.title").isEqualTo("Client non identifié");
    }

    @Test
    void unCorpsInvalideEstRefuseEn400() {
        String corps = """
                { "telephone": "abc",
                  "lignes": [ { "produitId": "%s", "quantite": 0 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU);

        assertThat(passer(client, nouvelleCle(), corps)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unProduitEnDoubleEstRefuseEn400() {
        String corps = """
                { "telephone": "770000001",
                  "lignes": [ { "produitId": "%1$s", "quantite": 1 },
                              { "produitId": "%1$s", "quantite": 2 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU);

        assertThat(passer(client, nouvelleCle(), corps)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unProduitInconnuOuDesactiveEstRefuseEn400AvecLaListe() {
        UUID inconnu = UUID.randomUUID();
        String corps = """
                { "telephone": "770000001",
                  "lignes": [ { "produitId": "%s", "quantite": 1 },
                              { "produitId": "%s", "quantite": 1 },
                              { "produitId": "%s", "quantite": 1 } ] }
                """.formatted(CatalogueEnMemoire.MARTEAU, inconnu, CatalogueEnMemoire.PERCEUSE_RETIREE);

        MvcTestResult reponse = passer(client, nouvelleCle(), corps);

        assertThat(reponse).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(reponse).bodyJson().extractingPath("$.produitsInconnus").asArray().containsExactly(inconnu.toString());
        assertThat(reponse).bodyJson().extractingPath("$.produitsDesactives").asArray()
                .containsExactly(CatalogueEnMemoire.PERCEUSE_RETIREE.toString());
        assertThat(lister(client, 0, 20)).bodyJson().extractingPath("$.totalElements").isEqualTo(0);
    }

    // ---------- Consulter et lister ----------

    @Test
    void leClientConsulteSaCommandeAvecLignesEtHistorique() {
        String id = JsonPath.read(corps(passer(client, nouvelleCle(), CORPS_VALIDE)), "$.id");

        MvcTestResult reponse = mvc.get().uri(URL + "/{id}", id).header("X-Client-Id", client).exchange();

        assertThat(reponse).hasStatusOk();
        assertThat(reponse).bodyJson().extractingPath("$.lignes").asArray().hasSize(2);
        assertThat(reponse).bodyJson().extractingPath("$.montantTotal").isEqualTo(2 * 4_500 + 5_500);
        assertThat(reponse).bodyJson().extractingPath("$.historique[0].survenuLe").isNotNull();
    }

    @Test
    void laDateDeCreationEstIdentiqueALaCreationEtALaRelecture() {
        MvcTestResult creation = passer(client, nouvelleCle(), CORPS_VALIDE);
        String id = JsonPath.read(corps(creation), "$.id");

        MvcTestResult relecture = mvc.get().uri(URL + "/{id}", id).header("X-Client-Id", client).exchange();

        // Garde-fou : Java (nanosecondes) et PostgreSQL (microsecondes) doivent donner la même date.
        assertThat((String) JsonPath.read(corps(relecture), "$.creeLe"))
                .isEqualTo(JsonPath.read(corps(creation), "$.creeLe"));
    }

    @Test
    void unClientQuiLitLaCommandeDUnAutreRecoit404() {
        String id = JsonPath.read(corps(passer(client, nouvelleCle(), CORPS_VALIDE)), "$.id");

        MvcTestResult reponse = mvc.get().uri(URL + "/{id}", id).header("X-Client-Id", "un-autre-client").exchange();

        // R-10 du cahier des charges : 404 et non 403, pour ne pas révéler que la commande existe.
        assertThat(reponse).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void uneCommandeInexistanteRepond404() {
        MvcTestResult reponse = mvc.get().uri(URL + "/{id}", UUID.randomUUID()).header("X-Client-Id", client).exchange();

        assertThat(reponse).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void laListeNeContientQueLesCommandesDuClientEtEstPaginee() {
        for (int i = 0; i < 3; i++) {
            passer(client, nouvelleCle(), CORPS_VALIDE);
        }
        passer("client-" + UUID.randomUUID(), nouvelleCle(), CORPS_VALIDE);

        MvcTestResult page0 = lister(client, 0, 2);

        assertThat(page0).hasStatusOk();
        assertThat(page0).bodyJson().extractingPath("$.contenu").asArray().hasSize(2);
        assertThat(page0).bodyJson().extractingPath("$.totalElements").isEqualTo(3);
        assertThat(page0).bodyJson().extractingPath("$.totalPages").isEqualTo(2);
        assertThat(lister(client, 1, 2)).bodyJson().extractingPath("$.contenu").asArray().hasSize(1);
    }

    @Test
    void uneTailleDePageTropGrandeEstRefuseeEn400() {
        assertThat(lister(client, 0, 500)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    // ---------- Outils ----------

    private MvcTestResult passer(String clientId, String cle, String corps) {
        return mvc.post().uri(URL)
                .header("X-Client-Id", clientId)
                .header("Idempotency-Key", cle)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corps)
                .exchange();
    }

    private MvcTestResult lister(String clientId, int page, int taille) {
        return mvc.get().uri(URL + "?page={page}&taille={taille}", page, taille)
                .header("X-Client-Id", clientId)
                .exchange();
    }

    private MvcTestResult attendrePuisPasser(CountDownLatch depart, String cle) {
        try {
            depart.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        return passer(client, cle, CORPS_VALIDE);
    }

    private static String nouvelleCle() {
        return UUID.randomUUID().toString();
    }

    private static String corps(MvcTestResult reponse) {
        try {
            return reponse.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

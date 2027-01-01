package com.quincaillerie.inventory.stock;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Les règles du stock, sans base ni Spring : disponible = physique − réservé, jamais négatif. */
class ArticleStockTest {

    private static final Instant MAINTENANT = Instant.parse("2027-01-15T10:32:00Z");

    @Test
    void leDisponibleEstLePhysiqueMoinsLeReserve() {
        var article = new ArticleStock(UUID.randomUUID(), 10, MAINTENANT);

        article.reserver(3, MAINTENANT);

        assertThat(article.disponible()).isEqualTo(7);
        assertThat(article.getQuantiteReservee()).isEqualTo(3);
    }

    @Test
    void onPeutReserverExactementToutLeDisponible() {
        var article = new ArticleStock(UUID.randomUUID(), 1, MAINTENANT);

        assertThat(article.peutReserver(1)).isTrue();
        article.reserver(1, MAINTENANT);
        assertThat(article.disponible()).isZero();
    }

    @Test
    void reserverPlusQueLeDisponibleEstRefuse() {
        var article = new ArticleStock(UUID.randomUUID(), 2, MAINTENANT);

        assertThat(article.peutReserver(3)).isFalse();
        assertThatThrownBy(() -> article.reserver(3, MAINTENANT)).isInstanceOf(IllegalStateException.class);
        assertThat(article.getQuantiteReservee()).isZero();
    }

    @Test
    void uneQuantiteNulleOuNegativeNEstPasUneReservation() {
        var article = new ArticleStock(UUID.randomUUID(), 5, MAINTENANT);

        assertThat(article.peutReserver(0)).isFalse();
        assertThat(article.peutReserver(-1)).isFalse();
    }

    @Test
    void unStockPhysiqueNegatifEstRefuse() {
        assertThatThrownBy(() -> new ArticleStock(UUID.randomUUID(), -1, MAINTENANT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sortirBaisseLePhysiqueEtLeReserveSansToucherAuDisponible() {
        ArticleStock article = new ArticleStock(UUID.randomUUID(), 10, Instant.EPOCH);
        article.reserver(3, Instant.EPOCH);

        article.sortir(3, Instant.EPOCH);

        assertThat(article.getQuantitePhysique()).isEqualTo(7);
        assertThat(article.getQuantiteReservee()).isZero();
        assertThat(article.disponible()).isEqualTo(7);
    }

    @Test
    void libererRendLeReserveDisponible() {
        ArticleStock article = new ArticleStock(UUID.randomUUID(), 10, Instant.EPOCH);
        article.reserver(3, Instant.EPOCH);

        article.liberer(3, Instant.EPOCH);

        assertThat(article.getQuantitePhysique()).isEqualTo(10);
        assertThat(article.disponible()).isEqualTo(10);
    }

    @Test
    void onNeSortNiNeLibereJamaisPlusQueLeReserve() {
        ArticleStock article = new ArticleStock(UUID.randomUUID(), 10, Instant.EPOCH);
        article.reserver(2, Instant.EPOCH);

        assertThatThrownBy(() -> article.sortir(3, Instant.EPOCH)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> article.liberer(0, Instant.EPOCH)).isInstanceOf(IllegalStateException.class);
        assertThat(article.getQuantiteReservee()).isEqualTo(2);
    }

    @Test
    void unAjustementNeFaitJamaisPasserLePhysiqueSousLeReserve() {
        ArticleStock article = new ArticleStock(UUID.randomUUID(), 10, Instant.EPOCH);
        article.reserver(4, Instant.EPOCH);

        assertThat(article.peutAjuster(-6)).isTrue();
        assertThat(article.peutAjuster(-7)).isFalse();
        assertThat(article.peutAjuster(0)).isFalse();
        assertThatThrownBy(() -> article.ajuster(-7, Instant.EPOCH)).isInstanceOf(IllegalStateException.class);

        article.ajuster(-6, Instant.EPOCH);
        assertThat(article.getQuantitePhysique()).isEqualTo(4);
        assertThat(article.disponible()).isZero();
    }

    @Test
    void unArticleEstSousLeSeuilQuandSonDisponibleEstStrictementInferieur() {
        ArticleStock article = new ArticleStock(UUID.randomUUID(), 5, Instant.EPOCH);
        assertThat(article.sousLeSeuil()).as("seuil 0 : jamais d'alerte").isFalse();

        article.definirSeuil(5, Instant.EPOCH);
        assertThat(article.sousLeSeuil()).as("5 disponibles, seuil 5").isFalse();

        article.reserver(1, Instant.EPOCH);
        assertThat(article.sousLeSeuil()).as("4 disponibles, seuil 5").isTrue();
        assertThatThrownBy(() -> article.definirSeuil(-1, Instant.EPOCH)).isInstanceOf(IllegalArgumentException.class);
    }
}

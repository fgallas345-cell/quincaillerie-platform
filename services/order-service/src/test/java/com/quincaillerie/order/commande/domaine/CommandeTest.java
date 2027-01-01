package com.quincaillerie.order.commande.domaine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests unitaires du domaine : aucune base, aucun Spring, exécution en millisecondes.
 * Ils vérifient les règles de la commande en isolation.
 */
class CommandeTest {

    private static final Instant MAINTENANT = Instant.parse("2027-01-15T10:32:00Z");
    private static final UUID MARTEAU = UUID.randomUUID();
    private static final UUID CIMENT = UUID.randomUUID();

    @Test
    void uneNouvelleCommandeEstEnAttenteAvecUneEntreeDHistorique() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        assertThat(commande.getStatut()).isEqualTo(StatutCommande.EN_ATTENTE);
        assertThat(commande.getHistorique())
                .singleElement()
                .satisfies(etape -> {
                    assertThat(etape.getStatut()).isEqualTo(StatutCommande.EN_ATTENTE);
                    assertThat(etape.getSurvenuLe()).isEqualTo(MAINTENANT);
                });
    }

    @Test
    void leMontantTotalEstLaSommeDesLignes() {
        Commande commande = creer(List.of(
                new LigneACreer(MARTEAU, "Marteau", 4_500, 2),
                new LigneACreer(CIMENT, "Ciment", 5_500, 3)));

        assertThat(commande.getMontantTotal()).isEqualTo(2 * 4_500 + 3 * 5_500);
        assertThat(commande.nombreArticles()).isEqualTo(5);
    }

    @Test
    void uneCommandeSansLigneEstRefusee() {
        assertThatThrownBy(() -> creer(List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("au moins une ligne");
    }

    @Test
    void unProduitEnDoubleEstRefuse() {
        assertThatThrownBy(() -> creer(List.of(
                new LigneACreer(MARTEAU, "Marteau", 4_500, 1),
                new LigneACreer(MARTEAU, "Marteau", 4_500, 2))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("en double");
    }

    @Test
    void unMontantQuiDebordeEstRefuseAuLieuDEtreFaux() {
        assertThatThrownBy(() -> creer(List.of(new LigneACreer(MARTEAU, "Marteau", Long.MAX_VALUE, 2))))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void laCommandeAppartientSeulementASonClient() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        assertThat(commande.appartientA("client-1")).isTrue();
        assertThat(commande.appartientA("client-2")).isFalse();
    }

    @Test
    void lesLignesNeSontPasModifiablesDeLExterieur() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        assertThatThrownBy(() -> commande.getLignes().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void leParcoursNormalVaJusquACONFIRMEEAvecUnHistoriqueDate() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));
        UUID reservation = UUID.randomUUID();
        UUID paiement = UUID.randomUUID();

        commande.marquerStockReserve(reservation, MAINTENANT.plusSeconds(1));
        commande.confirmerPaiement(paiement, MAINTENANT.plusSeconds(2));

        assertThat(commande.getStatut()).isEqualTo(StatutCommande.CONFIRMEE);
        assertThat(commande.getReservationId()).isEqualTo(reservation);
        assertThat(commande.getPaiementId()).isEqualTo(paiement);
        assertThat(commande.getHistorique()).extracting(HistoriqueStatut::getStatut)
                .containsExactly(StatutCommande.EN_ATTENTE, StatutCommande.STOCK_RESERVE, StatutCommande.CONFIRMEE);
        assertThat(commande.getHistorique().getLast().getSurvenuLe()).isEqualTo(MAINTENANT.plusSeconds(2));
    }

    @Test
    void lAnnulationGardeSonMotifDansLHistorique() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        commande.annuler("Stock insuffisant", MAINTENANT);

        assertThat(commande.getStatut()).isEqualTo(StatutCommande.ANNULEE);
        assertThat(commande.getHistorique().getLast().getMotif()).isEqualTo("Stock insuffisant");
    }

    @Test
    void unMotifTropLongEstCoupeA255Caracteres() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        commande.annuler("x".repeat(300), MAINTENANT);

        assertThat(commande.getHistorique().getLast().getMotif()).hasSize(Commande.MOTIF_MAX);
    }

    @Test
    void uneTransitionHorsDuCycleDeVieEstRefuseeSansRienChanger() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));

        // Payer une commande dont le stock n'est pas réservé : interdit.
        assertThatThrownBy(() -> commande.confirmerPaiement(UUID.randomUUID(), MAINTENANT))
                .isInstanceOf(TransitionInterditeException.class)
                .hasMessageContaining("EN_ATTENTE vers CONFIRMEE");
        assertThat(commande.getStatut()).isEqualTo(StatutCommande.EN_ATTENTE);
        assertThat(commande.getPaiementId()).isNull();
        assertThat(commande.getHistorique()).hasSize(1);
    }

    @Test
    void uneCommandeAnnuleeNeChangePlus() {
        Commande commande = creer(List.of(new LigneACreer(MARTEAU, "Marteau", 4_500, 1)));
        commande.annuler("Stock insuffisant", MAINTENANT);

        assertThatThrownBy(() -> commande.marquerStockReserve(UUID.randomUUID(), MAINTENANT))
                .isInstanceOf(TransitionInterditeException.class);
        assertThatThrownBy(() -> commande.annuler("encore", MAINTENANT))
                .isInstanceOf(TransitionInterditeException.class);
    }

    private static Commande creer(List<LigneACreer> lignes) {
        return Commande.creer("client-1", "770000001", "cle-12345678", "0".repeat(64), lignes, MAINTENANT);
    }
}

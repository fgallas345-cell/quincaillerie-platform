package com.quincaillerie.order.commande.domaine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Le cycle de vie du cahier des charges, transition par transition. */
class StatutCommandeTest {

    @ParameterizedTest(name = "{0} → {1} autorisée")
    @CsvSource({
            "EN_ATTENTE, STOCK_RESERVE", "EN_ATTENTE, ANNULEE",
            "STOCK_RESERVE, CONFIRMEE", "STOCK_RESERVE, ANNULEE",
            "CONFIRMEE, EN_PREPARATION", "EN_PREPARATION, PRETE", "PRETE, EN_LIVRAISON",
            "EN_LIVRAISON, LIVREE", "EN_LIVRAISON, ANNULEE"
    })
    void transitionsDuCycleDeVie(StatutCommande depuis, StatutCommande vers) {
        assertThat(depuis.peutPasserA(vers)).isTrue();
    }

    @ParameterizedTest(name = "{0} → {1} interdite")
    @CsvSource({
            // Sauter une étape.
            "EN_ATTENTE, CONFIRMEE", "STOCK_RESERVE, EN_PREPARATION",
            // Annuler une commande payée (hors périmètre V1).
            "CONFIRMEE, ANNULEE", "EN_PREPARATION, ANNULEE",
            // Revenir en arrière.
            "CONFIRMEE, STOCK_RESERVE", "LIVREE, EN_LIVRAISON",
            // Rester dans le même statut n'est pas une transition.
            "EN_ATTENTE, EN_ATTENTE"
    })
    void transitionsInterdites(StatutCommande depuis, StatutCommande vers) {
        assertThat(depuis.peutPasserA(vers)).isFalse();
    }

    @Test
    void seulesLIVREEEtANNULEESontFinales() {
        for (StatutCommande statut : StatutCommande.values()) {
            assertThat(statut.estFinal())
                    .as(statut.name())
                    .isEqualTo(statut == StatutCommande.LIVREE || statut == StatutCommande.ANNULEE);
            if (statut.estFinal()) {
                for (StatutCommande cible : StatutCommande.values()) {
                    assertThat(statut.peutPasserA(cible)).isFalse();
                }
            }
        }
    }
}

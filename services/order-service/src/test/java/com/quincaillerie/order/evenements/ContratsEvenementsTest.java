package com.quincaillerie.order.evenements;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Le vérificateur de contrats lui-même : il doit accepter l'exemple officiel et refuser un
 * message faux. Sans ce test, un mauvais chemin vers contracts/ ou des formats non vérifiés
 * rendraient tous les tests de conformité inutiles, sans que personne ne le voie.
 */
class ContratsEvenementsTest {

    private static String exempleOfficiel() throws IOException {
        return Files.readString(Path.of("..", "..", "contracts", "evenements", "exemples", "commande.creee.v1.json"));
    }

    @Test
    void lExempleOfficielEstConforme() throws IOException {
        assertThat(ContratsEvenements.violations("commande.creee", exempleOfficiel())).isEmpty();
    }

    @Test
    void unEventIdQuiNEstPasUnUuidEstRefuse() throws IOException {
        String faux = exempleOfficiel().replace("0f0e0d0c-0b0a-4908-8706-050403020101", "pas-un-uuid");

        assertThat(faux).contains("pas-un-uuid");
        assertThat(ContratsEvenements.violations("commande.creee", faux)).isNotEmpty();
    }

    @Test
    void uneQuantiteNulleEstRefusee() throws IOException {
        String faux = exempleOfficiel().replace("\"quantite\": 2", "\"quantite\": 0");

        assertThat(faux).contains("\"quantite\": 0");
        assertThat(ContratsEvenements.violations("commande.creee", faux)).isNotEmpty();
    }
}

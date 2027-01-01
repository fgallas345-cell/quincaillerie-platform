package com.quincaillerie.order.commun;

import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class IdentifiantConformeTest {

    private final IdentifiantConforme.Verificateur verificateur = new IdentifiantConforme.Verificateur();

    @ParameterizedTest(name = "{0} : conforme = {1}")
    @CsvSource({
            // version 4, variante RFC : le cas courant (UUID.randomUUID())
            "3b45c492-24a0-4dc0-87e7-557560b71185, true",
            "30000000-0000-4000-8000-000000000001, true",
            // version 7 (UUID triés dans le temps, RFC 9562)
            "018f4d3a-1b2c-7d4e-9f00-0a1b2c3d4e5f, true",
            // version 0 : refusé (ancien identifiant du lot 1)
            "00000000-0000-0000-0000-000000000001, false",
            // bonne version, mais variante non RFC (17e chiffre 0)
            "30000000-0000-4000-0000-000000000001, false"
    })
    void verifieVersionEtVariante(String texte, boolean attendu) {
        assertThat(verificateur.isValid(UUID.fromString(texte), null)).isEqualTo(attendu);
    }

    @ParameterizedTest(name = "absent : laissé à @NotNull")
    @CsvSource("ignoré")
    void unIdentifiantAbsentEstLaisseANotNull(String ignore) {
        assertThat(verificateur.isValid(null, null)).isTrue();
    }
}

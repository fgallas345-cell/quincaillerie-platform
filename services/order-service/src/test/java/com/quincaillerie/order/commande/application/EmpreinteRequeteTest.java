package com.quincaillerie.order.commande.application;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmpreinteRequeteTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void lEmpreinteEstUnSha256EnHexadecimal() {
        String empreinte = EmpreinteRequete.calculer(demande("770000001", new PasserCommande.Ligne(A, 1)));

        assertThat(empreinte).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void lOrdreDesLignesNeChangePasLEmpreinte() {
        String ab = EmpreinteRequete.calculer(demande("770000001",
                new PasserCommande.Ligne(A, 1), new PasserCommande.Ligne(B, 2)));
        String ba = EmpreinteRequete.calculer(demande("770000001",
                new PasserCommande.Ligne(B, 2), new PasserCommande.Ligne(A, 1)));

        assertThat(ab).isEqualTo(ba);
    }

    @Test
    void uneQuantiteDifferenteChangeLEmpreinte() {
        String une = EmpreinteRequete.calculer(demande("770000001", new PasserCommande.Ligne(A, 1)));
        String deux = EmpreinteRequete.calculer(demande("770000001", new PasserCommande.Ligne(A, 2)));

        assertThat(une).isNotEqualTo(deux);
    }

    @Test
    void unTelephoneDifferentChangeLEmpreinte() {
        String premier = EmpreinteRequete.calculer(demande("770000001", new PasserCommande.Ligne(A, 1)));
        String second = EmpreinteRequete.calculer(demande("770000002", new PasserCommande.Ligne(A, 1)));

        assertThat(premier).isNotEqualTo(second);
    }

    private static PasserCommande demande(String telephone, PasserCommande.Ligne... lignes) {
        return new PasserCommande("client-1", "cle-12345678", telephone, List.of(lignes));
    }
}

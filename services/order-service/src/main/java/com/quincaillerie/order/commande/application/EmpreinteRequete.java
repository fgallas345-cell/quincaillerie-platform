package com.quincaillerie.order.commande.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.stream.Collectors;

/**
 * Calcule l'empreinte SHA-256 d'une demande de commande.
 *
 * <p>Deux demandes identiques ont la même empreinte, même si les lignes arrivent dans un
 * autre ordre : les lignes sont triées avant le calcul (forme « canonique »).
 */
final class EmpreinteRequete {

    private EmpreinteRequete() {
    }

    static String calculer(PasserCommande demande) {
        String canonique = demande.telephone() + "|" + demande.lignes().stream()
                .sorted(Comparator.comparing(PasserCommande.Ligne::produitId))
                .map(ligne -> ligne.produitId() + ":" + ligne.quantite())
                .collect(Collectors.joining(";"));
        return HexFormat.of().formatHex(sha256(canonique));
    }

    private static byte[] sha256(String texte) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(texte.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 est obligatoire dans toute JVM : ce cas ne peut pas arriver.
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }
}

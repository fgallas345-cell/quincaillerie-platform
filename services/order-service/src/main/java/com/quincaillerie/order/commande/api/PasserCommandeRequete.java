package com.quincaillerie.order.commande.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.quincaillerie.order.commun.IdentifiantConforme;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corps JSON de {@code POST /api/v1/commandes}. Aucun prix : il serait ignoré de toute
 * façon, le prix vient du catalogue (EF-04).
 *
 * <pre>
 * { "telephone": "770000001",
 *   "lignes": [ { "produitId": "00000000-0000-4000-8000-000000000001", "quantite": 2 } ] }
 * </pre>
 */
public record PasserCommandeRequete(

        /* Numéro Mobile Money : 9 à 15 chiffres, « + » facultatif devant. */
        @NotBlank
        @Pattern(regexp = "^\\+?[0-9]{9,15}$", message = "doit contenir 9 à 15 chiffres, avec un + facultatif")
        String telephone,

        @NotEmpty
        @Size(max = 50, message = "50 lignes au plus")
        List<@NotNull @Valid LigneRequete> lignes) {

    public record LigneRequete(
            @NotNull @IdentifiantConforme UUID produitId,
            @NotNull @Min(1) @Max(1000) Integer quantite) {
    }

    /** Un produit n'apparaît qu'une fois : pour en commander plus, on augmente la quantité. */
    @AssertTrue(message = "un produit ne peut apparaître qu'une fois")
    public boolean isSansProduitEnDouble() {
        if (lignes == null) {
            return true; // déjà signalé par @NotEmpty
        }
        var vus = new HashSet<UUID>();
        return lignes.stream()
                .filter(Objects::nonNull)
                .map(LigneRequete::produitId)
                .filter(Objects::nonNull)
                .allMatch(vus::add);
    }
}

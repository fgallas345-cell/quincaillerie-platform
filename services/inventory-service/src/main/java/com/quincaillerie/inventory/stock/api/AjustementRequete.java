package com.quincaillerie.inventory.stock.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Un ajustement du gérant (EF-10) : une variation signée et son motif, obligatoire.
 *
 * @param variation +20 pour une réception, -3 pour de la casse ; jamais 0
 * @param motif     pourquoi (« Réception fournisseur », « Casse en rayon », « Inventaire »)
 */
public record AjustementRequete(
        @Schema(example = "20", description = "Variation signée du stock physique, non nulle")
        @NotNull @Min(-100_000) @Max(100_000) Integer variation,
        @Schema(example = "Réception fournisseur, bon n° 1542")
        @NotBlank @Size(max = 255) String motif) {

    /** Une variation nulle ne change rien : c'est sûrement une erreur de saisie. */
    @AssertTrue(message = "la variation ne peut pas être nulle")
    @Schema(hidden = true)
    public boolean isVariationNonNulle() {
        return variation == null || variation != 0;
    }
}

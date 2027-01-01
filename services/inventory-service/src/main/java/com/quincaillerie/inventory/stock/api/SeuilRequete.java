package com.quincaillerie.inventory.stock.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** EF-14 : le seuil d'alerte d'un article ; 0 désactive l'alerte. */
public record SeuilRequete(
        @Schema(example = "5") @NotNull @Min(0) @Max(100_000) Integer seuilAlerte) {
}

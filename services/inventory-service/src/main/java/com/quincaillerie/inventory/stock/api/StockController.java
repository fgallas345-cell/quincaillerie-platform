package com.quincaillerie.inventory.stock.api;

import java.util.UUID;

import com.quincaillerie.inventory.securite.GerantCourant;
import com.quincaillerie.inventory.stock.ServiceStock;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API du stock, réservée au gérant (cahier des charges ; contrôle par ControleAccesGerant, avant
 * même la validation). Aucune règle métier ici : elle traduit
 * HTTP en appels à ServiceStock. Le stock n'est jamais fixé directement : il change par des
 * mouvements tracés (EF-10).
 */
@RestController
@RequestMapping("/api/v1/stocks")
@Tag(name = "Stock", description = "Consulter le stock, l'ajuster avec un motif, fixer les seuils d'alerte")
public class StockController {

    private static final String PROBLEME = "application/problem+json";

    private final ServiceStock service;
    private final GerantCourant gerant;

    public StockController(ServiceStock service, GerantCourant gerant) {
        this.service = service;
        this.gerant = gerant;
    }

    @GetMapping
    @Operation(summary = "Lister le stock", description = "Avec sousSeuil=true : seulement les articles dont le "
            + "disponible est sous le seuil d'alerte (EF-14).")
    @ApiResponse(responseCode = "200", description = "Une page d'articles")
    @ApiResponse(responseCode = "401", description = "Appelant non identifié",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "403", description = "Réservé au gérant",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public StockVues.PageArticles lister(
            @Parameter(description = "Seulement les articles sous leur seuil d'alerte")
            @RequestParam(defaultValue = "false") boolean sousSeuil,
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Nombre d'articles par page, de 1 à 200")
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int taille) {
        return StockVues.PageArticles.de(service.lister(sousSeuil, page, taille));
    }

    @GetMapping("/{produitId}")
    @Operation(summary = "Consulter un article", description = "Quantités et 20 derniers mouvements.")
    @ApiResponse(responseCode = "200", description = "L'article et son historique")
    @ApiResponse(responseCode = "404", description = "Aucun stock pour ce produit",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public StockVues.Detail consulter(@PathVariable UUID produitId) {
        return StockVues.Detail.de(service.consulter(produitId));
    }

    @PostMapping("/{produitId}/mouvements")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Ajuster le stock (EF-10)", description = "Variation signée et motif obligatoire ; "
            + "l'auteur et la date sont enregistrés. Le stock ne peut pas passer sous la quantité réservée.")
    @ApiResponse(responseCode = "201", description = "Mouvement enregistré ; l'article à jour et son historique")
    @ApiResponse(responseCode = "400", description = "Variation nulle, hors limites, ou motif absent",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Aucun stock pour ce produit",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Le stock passerait sous la quantité réservée",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public StockVues.Detail ajuster(@PathVariable UUID produitId, @Valid @RequestBody AjustementRequete requete) {
        String auteur = gerant.exiger();
        return StockVues.Detail.de(service.ajuster(produitId, requete.variation(), requete.motif(), auteur));
    }

    @PatchMapping("/{produitId}")
    @Operation(summary = "Fixer le seuil d'alerte (EF-14)", description = "0 désactive l'alerte.")
    @ApiResponse(responseCode = "200", description = "L'article à jour")
    @ApiResponse(responseCode = "404", description = "Aucun stock pour ce produit",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public StockVues.Article definirSeuil(@PathVariable UUID produitId, @Valid @RequestBody SeuilRequete requete) {
        String auteur = gerant.exiger();
        return StockVues.Article.de(service.definirSeuil(produitId, requete.seuilAlerte(), auteur));
    }
}

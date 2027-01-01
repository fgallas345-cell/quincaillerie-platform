package com.quincaillerie.order.commande.api;

import java.net.URI;
import java.util.UUID;

import com.quincaillerie.order.commande.application.CommandeService;
import com.quincaillerie.order.commande.application.CommandeVues;
import com.quincaillerie.order.commande.application.PasserCommande;
import com.quincaillerie.order.commande.application.SagaCommande;
import com.quincaillerie.order.securite.ClientCourant;
import com.quincaillerie.order.securite.RoleCourant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * API REST des commandes. Le contrôleur ne contient aucune règle métier : il traduit
 * HTTP en appels au service, et les résultats en réponses HTTP.
 *
 * <p>Les annotations {@code @Operation}, {@code @ApiResponse}... ne changent pas le
 * comportement : elles alimentent la documentation OpenAPI ({@code /v3/api-docs}).
 */
@RestController
@RequestMapping("/api/v1/commandes")
@Tag(name = "Commandes", description = "Passer, consulter, lister et annuler ses commandes")
public class CommandeController {

    /** En-tête ajouté quand la réponse est celle d'une commande déjà créée avec la même clé. */
    static final String EN_TETE_REJOUEE = "Idempotent-Replayed";
    private static final String PROBLEME = "application/problem+json";

    private final CommandeService service;
    private final SagaCommande saga;
    private final ClientCourant clientCourant;
    private final RoleCourant roleCourant;

    public CommandeController(CommandeService service, SagaCommande saga, ClientCourant clientCourant,
                              RoleCourant roleCourant) {
        this.service = service;
        this.saga = saga;
        this.clientCourant = clientCourant;
        this.roleCourant = roleCourant;
    }

    /**
     * Passe une commande. Répond 202 Accepted et non 201 Created : la commande est
     * enregistrée, mais la suite (stock, paiement) est asynchrone (cahier des charges).
     */
    @PostMapping
    @Operation(summary = "Passer une commande",
            description = "Crée une commande EN_ATTENTE. Les prix viennent du catalogue, jamais de la requête. "
                    + "Rejouer la même Idempotency-Key avec le même corps renvoie la même commande.")
    @ApiResponse(responseCode = "202", description = "Commande enregistrée (ou rejouée)",
            headers = {
                    @Header(name = "Location", description = "Adresse de la commande"),
                    @Header(name = EN_TETE_REJOUEE, description = "true si la commande existait déjà pour cette clé")})
    @ApiResponse(responseCode = "400", description = "Données invalides, ou produit inconnu ou désactivé",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "Client non identifié",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Idempotency-Key déjà utilisée pour une autre commande",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<CommandeVues.Detail> passer(
            @Parameter(description = "Clé unique par commande, générée par l'interface (un UUID convient)",
                    example = "3f1c2a9e-6b0d-4c1e-9f7a-2d5b8e4a1c03")
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "^[A-Za-z0-9_-]{8,64}$",
                    message = "8 à 64 caractères parmi lettres, chiffres, - et _") String idempotencyKey,
            @Valid @RequestBody PasserCommandeRequete requete) {

        var demande = new PasserCommande(clientCourant.identifiant(), idempotencyKey, requete.telephone(),
                requete.lignes().stream()
                        .map(ligne -> new PasserCommande.Ligne(ligne.produitId(), ligne.quantite()))
                        .toList());
        var passage = service.passer(demande);

        URI adresse = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(passage.commande().id()).toUri();
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(adresse)
                .header(EN_TETE_REJOUEE, String.valueOf(passage.rejouee()))
                .body(passage.commande());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulter une de ses commandes", description = "Statut actuel, lignes et historique daté.")
    @ApiResponse(responseCode = "200", description = "La commande")
    @ApiResponse(responseCode = "404", description = "Commande inexistante ou appartenant à un autre client",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public CommandeVues.Detail consulter(@PathVariable UUID id) {
        return service.consulter(clientCourant.identifiant(), id);
    }

    /**
     * EF-08 : annuler avant le paiement. Le client annule les siennes, le gérant toutes. Le stock
     * réservé est libéré ; un paiement qui arriverait ensuite serait remboursé (R-04).
     */
    @PostMapping("/{id}/annulation")
    @Operation(summary = "Annuler une commande avant son paiement",
            description = "Possible en EN_ATTENTE ou STOCK_RESERVE. Le gérant (en-tête X-Role: GERANT, "
                    + "provisoire jusqu'au lot 5) peut annuler toutes les commandes.")
    @ApiResponse(responseCode = "200", description = "La commande, ANNULEE")
    @ApiResponse(responseCode = "404", description = "Commande inexistante ou appartenant à un autre client",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Commande déjà payée ou déjà annulée",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public CommandeVues.Detail annuler(@PathVariable UUID id) {
        boolean gerant = roleCourant.estGerant();
        // Le gérant n'a pas à se déclarer client : l'identifiant n'est lu que pour un client.
        return saga.annulerALaDemande(id, gerant ? null : clientCourant.identifiant(), gerant);
    }

    @GetMapping
    @Operation(summary = "Lister ses commandes", description = "Les plus récentes d'abord, par pages.")
    @ApiResponse(responseCode = "200", description = "Une page de commandes")
    @ApiResponse(responseCode = "400", description = "Page ou taille hors limites",
            content = @Content(mediaType = PROBLEME, schema = @Schema(implementation = ProblemDetail.class)))
    public CommandeVues.Page<CommandeVues.Resume> lister(
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Nombre de commandes par page, de 1 à 100")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int taille) {
        return service.lister(clientCourant.identifiant(), page, taille);
    }
}

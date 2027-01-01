package com.quincaillerie.order.commande.api;

import java.net.URI;
import java.util.UUID;

import com.quincaillerie.order.commande.application.CommandeService;
import com.quincaillerie.order.commande.application.CommandeVues;
import com.quincaillerie.order.commande.application.PasserCommande;
import com.quincaillerie.order.securite.ClientCourant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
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
 */
@RestController
@RequestMapping("/api/v1/commandes")
public class CommandeController {

    /** En-tête ajouté quand la réponse est celle d'une commande déjà créée avec la même clé. */
    static final String EN_TETE_REJOUEE = "Idempotent-Replayed";

    private final CommandeService service;
    private final ClientCourant clientCourant;

    public CommandeController(CommandeService service, ClientCourant clientCourant) {
        this.service = service;
        this.clientCourant = clientCourant;
    }

    /**
     * Passe une commande. Répond 202 Accepted et non 201 Created : la commande est
     * enregistrée, mais la suite (stock, paiement) est asynchrone (cahier des charges).
     */
    @PostMapping
    public ResponseEntity<CommandeVues.Detail> passer(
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
    public CommandeVues.Detail consulter(@PathVariable UUID id) {
        return service.consulter(clientCourant.identifiant(), id);
    }

    @GetMapping
    public CommandeVues.Page<CommandeVues.Resume> lister(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int taille) {
        return service.lister(clientCourant.identifiant(), page, taille);
    }
}

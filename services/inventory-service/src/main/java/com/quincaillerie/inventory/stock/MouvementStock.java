package com.quincaillerie.inventory.stock;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Un changement du stock physique, avec son auteur, sa date et son motif (EF-10). Écrit une fois,
 * jamais modifié : l'historique explique chaque chiffre du stock.
 */
@Entity
@Table(name = "mouvement_stock")
public class MouvementStock {

    public enum Type { AJUSTEMENT, VENTE }

    /** L'auteur d'une vente : le service lui-même, la commande est dans {@code commandeId}. */
    public static final String AUTEUR_SYSTEME = "inventory-service";

    @Id
    private UUID id;

    @Column(name = "produit_id", nullable = false)
    private UUID produitId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;

    @Column(nullable = false)
    private int variation;

    @Column(name = "physique_apres", nullable = false)
    private int physiqueApres;

    @Column(nullable = false, length = 255)
    private String motif;

    @Column(nullable = false, length = 64)
    private String auteur;

    @Column(name = "commande_id")
    private UUID commandeId;

    @Column(name = "survenu_le", nullable = false)
    private Instant survenuLe;

    protected MouvementStock() {
    }

    private MouvementStock(ArticleStock article, Type type, int variation, String motif, String auteur,
                           UUID commandeId, Instant maintenant) {
        this.id = UUID.randomUUID();
        this.produitId = article.getProduitId();
        this.type = type;
        this.variation = variation;
        // Appelé APRÈS la modification de l'article : c'est bien le stock qui en résulte.
        this.physiqueApres = article.getQuantitePhysique();
        this.motif = Objects.requireNonNull(motif, "motif");
        this.auteur = Objects.requireNonNull(auteur, "auteur");
        this.commandeId = commandeId;
        this.survenuLe = maintenant;
    }

    static MouvementStock ajustement(ArticleStock article, int variation, String motif, String auteur,
                                     Instant maintenant) {
        return new MouvementStock(article, Type.AJUSTEMENT, variation, motif, auteur, null, maintenant);
    }

    static MouvementStock vente(ArticleStock article, int quantite, UUID commandeId, Instant maintenant) {
        return new MouvementStock(article, Type.VENTE, -quantite, "Vente : commande confirmée", AUTEUR_SYSTEME,
                commandeId, maintenant);
    }

    public UUID getId() {
        return id;
    }

    public UUID getProduitId() {
        return produitId;
    }

    public Type getType() {
        return type;
    }

    public int getVariation() {
        return variation;
    }

    public int getPhysiqueApres() {
        return physiqueApres;
    }

    public String getMotif() {
        return motif;
    }

    public String getAuteur() {
        return auteur;
    }

    public UUID getCommandeId() {
        return commandeId;
    }

    public Instant getSurvenuLe() {
        return survenuLe;
    }
}

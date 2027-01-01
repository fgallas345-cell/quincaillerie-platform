package com.quincaillerie.inventory.stock;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Le stock d'un produit. Cahier des charges : disponible = physique − réservé, jamais négatif.
 * La règle est ici, et aussi dans la base (contrainte ck_article_disponible_positif).
 */
@Entity
@Table(name = "article_stock")
public class ArticleStock {

    @Id
    @Column(name = "produit_id")
    private UUID produitId;

    @Column(name = "quantite_physique", nullable = false)
    private int quantitePhysique;

    @Column(name = "quantite_reservee", nullable = false)
    private int quantiteReservee;

    @Column(name = "modifie_le", nullable = false)
    private Instant modifieLe;

    /**
     * Verrou optimiste. Chaque modification fait « UPDATE … WHERE version = ? » : si une autre
     * transaction a modifié l'article entre-temps, aucune ligne ne correspond, et Hibernate lève
     * une exception au lieu d'écraser son travail (R-09).
     */
    @Version
    private Long version;

    protected ArticleStock() {
    }

    public ArticleStock(UUID produitId, int quantitePhysique, Instant maintenant) {
        if (quantitePhysique < 0) {
            throw new IllegalArgumentException("Stock physique négatif : " + quantitePhysique);
        }
        this.produitId = produitId;
        this.quantitePhysique = quantitePhysique;
        this.modifieLe = maintenant;
    }

    public int disponible() {
        return quantitePhysique - quantiteReservee;
    }

    public boolean peutReserver(int quantite) {
        return quantite > 0 && quantite <= disponible();
    }

    void reserver(int quantite, Instant maintenant) {
        if (!peutReserver(quantite)) {
            throw new IllegalStateException("Réservation impossible : " + quantite + " demandés, "
                    + disponible() + " disponibles pour " + produitId);
        }
        quantiteReservee += quantite;
        modifieLe = maintenant;
    }

    public UUID getProduitId() {
        return produitId;
    }

    public int getQuantitePhysique() {
        return quantitePhysique;
    }

    public int getQuantiteReservee() {
        return quantiteReservee;
    }
}

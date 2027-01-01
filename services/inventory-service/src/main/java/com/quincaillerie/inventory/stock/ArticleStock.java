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

    /** EF-14 : sous ce disponible, l'article apparaît dans les alertes du back-office. */
    @Column(name = "seuil_alerte", nullable = false)
    private int seuilAlerte;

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

    /**
     * La commande est payée : les articles réservés quittent le magasin. Le physique et le
     * réservé baissent ensemble : le disponible ne change pas (il avait baissé à la réservation).
     */
    void sortir(int quantite, Instant maintenant) {
        verifierReserve(quantite);
        quantitePhysique -= quantite;
        quantiteReservee -= quantite;
        modifieLe = maintenant;
    }

    /** La commande est annulée : les articles réservés redeviennent disponibles. */
    void liberer(int quantite, Instant maintenant) {
        verifierReserve(quantite);
        quantiteReservee -= quantite;
        modifieLe = maintenant;
    }

    private void verifierReserve(int quantite) {
        if (quantite <= 0 || quantite > quantiteReservee) {
            throw new IllegalStateException("Quantité réservée insuffisante : " + quantite + " demandés, "
                    + quantiteReservee + " réservés pour " + produitId);
        }
    }

    /**
     * Vrai si l'ajustement est possible : le physique ne descend jamais sous ce qui est déjà
     * promis à des commandes (le réservé), ni sous zéro.
     */
    public boolean peutAjuster(int variation) {
        long apres = (long) quantitePhysique + variation;
        return variation != 0 && apres >= quantiteReservee && apres <= Integer.MAX_VALUE;
    }

    /** EF-10 : ajustement du gérant (réception, casse, inventaire), par variation signée. */
    void ajuster(int variation, Instant maintenant) {
        if (!peutAjuster(variation)) {
            throw new IllegalStateException("Ajustement impossible : " + variation + " sur " + quantitePhysique
                    + " (dont " + quantiteReservee + " réservés) pour " + produitId);
        }
        quantitePhysique += variation;
        modifieLe = maintenant;
    }

    void definirSeuil(int seuil, Instant maintenant) {
        if (seuil < 0) {
            throw new IllegalArgumentException("Seuil négatif : " + seuil);
        }
        seuilAlerte = seuil;
        modifieLe = maintenant;
    }

    /** EF-14 : strictement sous le seuil. Seuil 0 (par défaut) : jamais d'alerte. */
    public boolean sousLeSeuil() {
        return disponible() < seuilAlerte;
    }

    public int getSeuilAlerte() {
        return seuilAlerte;
    }

    public Instant getModifieLe() {
        return modifieLe;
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

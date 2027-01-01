package com.quincaillerie.order.commande.domaine;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Une ligne de commande : un produit, son prix figé et sa quantité.
 * Créée uniquement par {@link Commande} : elle n'a pas d'existence seule.
 */
@Entity
@Table(name = "ligne_commande")
public class LigneCommande {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commande_id")
    private Commande commande;

    @Column(name = "produit_id", nullable = false)
    private UUID produitId;

    @Column(name = "nom_produit", nullable = false, length = 200)
    private String nomProduit;

    /** Prix unitaire en FCFA, copié du catalogue au moment de la commande (EF-04). */
    @Column(name = "prix_unitaire", nullable = false)
    private long prixUnitaire;

    @Column(nullable = false)
    private int quantite;

    /** Constructeur vide exigé par JPA ; protected pour qu'on ne l'utilise pas ailleurs. */
    protected LigneCommande() {
    }

    LigneCommande(Commande commande, UUID produitId, String nomProduit, long prixUnitaire, int quantite) {
        this.id = UUID.randomUUID();
        this.commande = commande;
        this.produitId = produitId;
        this.nomProduit = nomProduit;
        this.prixUnitaire = prixUnitaire;
        this.quantite = quantite;
    }

    /** Montant de la ligne. {@code multiplyExact} lève une erreur au lieu de déborder en silence. */
    public long sousTotal() {
        return Math.multiplyExact(prixUnitaire, quantite);
    }

    public UUID getId() {
        return id;
    }

    public UUID getProduitId() {
        return produitId;
    }

    public String getNomProduit() {
        return nomProduit;
    }

    public long getPrixUnitaire() {
        return prixUnitaire;
    }

    public int getQuantite() {
        return quantite;
    }
}

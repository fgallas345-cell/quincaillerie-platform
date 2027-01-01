package com.quincaillerie.order.commande.domaine;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Un changement de statut daté (EF-07 : le client voit l'historique daté).
 * Une entrée n'est jamais modifiée : l'historique ne fait que s'allonger.
 */
@Entity
@Table(name = "historique_statut")
public class HistoriqueStatut {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commande_id")
    private Commande commande;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutCommande statut;

    @Column(length = 255)
    private String motif;

    @Column(name = "survenu_le", nullable = false)
    private Instant survenuLe;

    protected HistoriqueStatut() {
    }

    HistoriqueStatut(Commande commande, StatutCommande statut, String motif, Instant survenuLe) {
        this.id = UUID.randomUUID();
        this.commande = commande;
        this.statut = statut;
        this.motif = motif;
        this.survenuLe = survenuLe;
    }

    public StatutCommande getStatut() {
        return statut;
    }

    public String getMotif() {
        return motif;
    }

    public Instant getSurvenuLe() {
        return survenuLe;
    }
}

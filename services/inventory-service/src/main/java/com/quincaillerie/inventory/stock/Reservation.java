package com.quincaillerie.inventory.stock;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/** Une réservation : tout le stock d'une commande (EF-05). */
@Entity
@Table(name = "reservation")
public class Reservation {

    public enum Statut { ACTIVE, CONFIRMEE, LIBEREE }

    /** Une ligne : un produit et la quantité réservée. Pas d'identité propre. */
    @Embeddable
    public record Ligne(@Column(name = "produit_id") UUID produitId, @Column(name = "quantite") int quantite) {
    }

    @Id
    private UUID id;

    @Column(name = "commande_id", nullable = false)
    private UUID commandeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Statut statut;

    @Column(name = "cree_le", nullable = false)
    private Instant creeLe;

    @Column(name = "modifie_le", nullable = false)
    private Instant modifieLe;

    @ElementCollection
    @CollectionTable(name = "ligne_reservation", joinColumns = @JoinColumn(name = "reservation_id"))
    private List<Ligne> lignes = new ArrayList<>();

    protected Reservation() {
    }

    Reservation(UUID commandeId, List<Ligne> lignes, Instant maintenant) {
        this.id = UUID.randomUUID();
        this.commandeId = commandeId;
        this.statut = Statut.ACTIVE;
        this.creeLe = maintenant;
        this.modifieLe = maintenant;
        this.lignes.addAll(lignes);
    }

    /** La commande est payée : la réservation est consommée. */
    void confirmer(Instant maintenant) {
        terminer(Statut.CONFIRMEE, maintenant);
    }

    /** La commande est annulée : la réservation est rendue. */
    void liberer(Instant maintenant) {
        terminer(Statut.LIBEREE, maintenant);
    }

    /** Une réservation ne se termine qu'une fois, et seulement depuis ACTIVE. */
    private void terminer(Statut fin, Instant maintenant) {
        if (statut != Statut.ACTIVE) {
            throw new IllegalStateException("Réservation " + id + " déjà " + statut);
        }
        statut = fin;
        modifieLe = maintenant;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCommandeId() {
        return commandeId;
    }

    public Statut getStatut() {
        return statut;
    }

    public List<Ligne> getLignes() {
        return Collections.unmodifiableList(lignes);
    }
}

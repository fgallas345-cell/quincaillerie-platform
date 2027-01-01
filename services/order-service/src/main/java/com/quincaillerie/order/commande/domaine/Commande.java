package com.quincaillerie.order.commande.domaine;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Racine de l'agrégat « commande » : on ne crée et ne modifie ses lignes et son historique
 * qu'à travers elle. Ses règles (au moins une ligne, pas de produit en double, montant
 * calculé) sont donc vérifiées à un seul endroit.
 *
 * <p>Pas de setters publics : l'état change uniquement par des méthodes métier.
 */
@Entity
@Table(name = "commande")
public class Commande {

    public static final int MOTIF_MAX = 255;

    @Id
    private UUID id;

    @Column(name = "client_id", nullable = false, length = 64)
    private String clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutCommande statut;

    @Column(nullable = false, length = 20)
    private String telephone;

    @Column(name = "montant_total", nullable = false)
    private long montantTotal;

    @Column(name = "idempotency_key", nullable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "empreinte_requete", nullable = false, length = 64)
    private String empreinteRequete;

    /** Renvoyé par inventory-service (stock.reserve). */
    @Column(name = "reservation_id")
    private UUID reservationId;

    /** Échéance du paiement (EF-09) : au-delà, la commande STOCK_RESERVE est annulée. */
    @Column(name = "expire_le")
    private Instant expireLe;

    /** Relie les logs et les messages de cette commande dans tous les services. */
    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    /** Renvoyé par payment-service (paiement.reussi). */
    @Column(name = "paiement_id")
    private UUID paiementId;

    @Column(name = "cree_le", nullable = false)
    private Instant creeLe;

    @Column(name = "modifie_le", nullable = false)
    private Instant modifieLe;

    /**
     * Verrou optimiste. Type objet (Long, pas long) : tant qu'il vaut null, Spring Data
     * sait que l'entité est nouvelle et fait un INSERT direct, sans SELECT préalable.
     */
    @Version
    private Long version;

    @OneToMany(mappedBy = "commande", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<LigneCommande> lignes = new ArrayList<>();

    @OneToMany(mappedBy = "commande", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("survenuLe ASC")
    private List<HistoriqueStatut> historique = new ArrayList<>();

    protected Commande() {
    }

    /**
     * Crée une commande EN_ATTENTE. Les prix des lignes viennent du catalogue, jamais du
     * client (EF-04) : c'est l'appelant qui les a lus dans le catalogue.
     */
    public static Commande creer(String clientId, String telephone, String idempotencyKey,
                                 String empreinteRequete, List<LigneACreer> lignes, String correlationId,
                                 Instant maintenant) {
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(telephone, "telephone");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(empreinteRequete, "empreinteRequete");
        Objects.requireNonNull(maintenant, "maintenant");
        if (lignes == null || lignes.isEmpty()) {
            throw new IllegalArgumentException("Une commande contient au moins une ligne");
        }
        var produits = new HashSet<UUID>();
        for (LigneACreer ligne : lignes) {
            if (!produits.add(ligne.produitId())) {
                throw new IllegalArgumentException("Produit en double dans la commande : " + ligne.produitId());
            }
        }

        var commande = new Commande();
        commande.id = UUID.randomUUID();
        commande.clientId = clientId;
        commande.telephone = telephone;
        commande.idempotencyKey = idempotencyKey;
        commande.empreinteRequete = empreinteRequete;
        commande.correlationId = correlationId;
        commande.creeLe = maintenant;
        commande.modifieLe = maintenant;
        for (LigneACreer ligne : lignes) {
            commande.lignes.add(new LigneCommande(commande, ligne.produitId(), ligne.nomProduit(),
                    ligne.prixUnitaire(), ligne.quantite()));
        }
        commande.montantTotal = commande.lignes.stream()
                .mapToLong(LigneCommande::sousTotal)
                .reduce(0L, Math::addExact);
        commande.changerStatut(StatutCommande.EN_ATTENTE, null, maintenant);
        return commande;
    }

    /**
     * Le stock est réservé (stock.reserve) : la commande attend maintenant son paiement, au plus
     * {@code delaiPaiement} (15 min, EF-09).
     */
    public void marquerStockReserve(UUID reservation, Instant maintenant, Duration delaiPaiement) {
        passerA(StatutCommande.STOCK_RESERVE, null, maintenant);
        this.reservationId = Objects.requireNonNull(reservation, "reservation");
        this.expireLe = maintenant.plus(delaiPaiement);
    }

    /** Vrai si la commande attend son paiement et que l'échéance est passée. */
    public boolean paiementExpire(Instant maintenant) {
        return statut == StatutCommande.STOCK_RESERVE && expireLe != null && !maintenant.isBefore(expireLe);
    }

    /**
     * EF-08 : annulable par le client ou le gérant seulement avant paiement. (L'annulation
     * après un troisième échec de livraison est une autre règle, au lot de la livraison.)
     */
    public boolean estAnnulableAvantPaiement() {
        return statut == StatutCommande.EN_ATTENTE || statut == StatutCommande.STOCK_RESERVE;
    }

    /** Le paiement a réussi (paiement.reussi) : la commande est confirmée. */
    public void confirmerPaiement(UUID paiement, Instant maintenant) {
        passerA(StatutCommande.CONFIRMEE, null, maintenant);
        this.paiementId = Objects.requireNonNull(paiement, "paiement");
    }

    /** Annule la commande ; le motif est gardé dans l'historique (EF-07). */
    public void annuler(String motif, Instant maintenant) {
        passerA(StatutCommande.ANNULEE, motifBorne(Objects.requireNonNull(motif, "motif")), maintenant);
    }

    /** Le seul chemin pour changer de statut après la création : la transition est contrôlée. */
    private void passerA(StatutCommande cible, String motif, Instant maintenant) {
        if (!statut.peutPasserA(cible)) {
            throw new TransitionInterditeException(statut, cible);
        }
        changerStatut(cible, motif, maintenant);
    }

    /** Colonne motif : 255 caractères au plus (et champ motif des contrats, même limite). */
    public static String motifBorne(String motif) {
        return motif.length() <= MOTIF_MAX ? motif : motif.substring(0, MOTIF_MAX);
    }

    private void changerStatut(StatutCommande nouveau, String motif, Instant maintenant) {
        this.statut = nouveau;
        this.modifieLe = maintenant;
        this.historique.add(new HistoriqueStatut(this, nouveau, motif, maintenant));
    }

    /** Vrai si cette commande appartient au client donné (contrôle du propriétaire). */
    public boolean appartientA(String client) {
        return clientId.equals(client);
    }

    public int nombreArticles() {
        return lignes.stream().mapToInt(LigneCommande::getQuantite).sum();
    }

    public UUID getId() {
        return id;
    }

    public String getClientId() {
        return clientId;
    }

    public StatutCommande getStatut() {
        return statut;
    }

    public String getTelephone() {
        return telephone;
    }

    public long getMontantTotal() {
        return montantTotal;
    }

    public String getEmpreinteRequete() {
        return empreinteRequete;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public Instant getExpireLe() {
        return expireLe;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public UUID getPaiementId() {
        return paiementId;
    }

    public Instant getCreeLe() {
        return creeLe;
    }

    /** Vue en lecture seule : personne ne peut ajouter une ligne en dehors de la commande. */
    public List<LigneCommande> getLignes() {
        return Collections.unmodifiableList(lignes);
    }

    public List<HistoriqueStatut> getHistorique() {
        return Collections.unmodifiableList(historique);
    }
}

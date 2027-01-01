package com.quincaillerie.order.commande.domaine;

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
                                 String empreinteRequete, List<LigneACreer> lignes, Instant maintenant) {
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

package com.quincaillerie.inventory.evenements;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Une ligne de la table outbox : un événement à publier, ou déjà publié. */
@Entity
@Table(name = "outbox")
public class MessageSortant {

    private static final int LONGUEUR_ERREUR = 500;

    @Id
    private UUID id;

    /** Attribué par PostgreSQL (IDENTITY) : l'ordre d'écriture, donc l'ordre d'envoi. */
    @Column(name = "numero", insertable = false, updatable = false)
    private Long numero;

    @Column(nullable = false, length = 64)
    private String type;

    /** Le message complet en JSON ; JSONB côté PostgreSQL. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String contenu;

    @Column(name = "cree_le", nullable = false)
    private Instant creeLe;

    @Column(name = "publie_le")
    private Instant publieLe;

    @Column(nullable = false)
    private int tentatives;

    @Column(name = "derniere_erreur", length = LONGUEUR_ERREUR)
    private String derniereErreur;

    protected MessageSortant() {
    }

    MessageSortant(UUID id, String type, String contenu, Instant creeLe) {
        this.id = id;
        this.type = type;
        this.contenu = contenu;
        this.creeLe = creeLe;
    }

    void marquerPublie(Instant maintenant) {
        this.publieLe = maintenant;
        this.derniereErreur = null;
    }

    void noterEchec(String erreur) {
        this.tentatives++;
        this.derniereErreur = erreur.length() > LONGUEUR_ERREUR ? erreur.substring(0, LONGUEUR_ERREUR) : erreur;
    }

    public UUID getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public String getContenu() {
        return contenu;
    }

    public Instant getPublieLe() {
        return publieLe;
    }

    public int getTentatives() {
        return tentatives;
    }

    public String getDerniereErreur() {
        return derniereErreur;
    }
}

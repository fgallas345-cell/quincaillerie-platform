package com.quincaillerie.inventory.stock;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotence des consommateurs (ADR-0008, R-05) : chaque eventId traité est enregistré dans
 * la table evenement_traite, DANS la transaction qui applique son effet.
 *
 * <p>Si le message revient (doublon de l'outbox, nouvelle livraison après une panne), l'insertion
 * ne fait rien (ON CONFLICT DO NOTHING) et le message est ignoré. Si le traitement échoue, la
 * transaction est annulée, l'insertion aussi : le message sera bien retraité.
 */
@Component
public class RegistreIdempotence {

    private final JdbcTemplate jdbc;
    private final Clock horloge;

    public RegistreIdempotence(JdbcTemplate jdbc, Clock horloge) {
        this.jdbc = jdbc;
        this.horloge = horloge;
    }

    /**
     * Retient l'annulation d'une commande, qu'une réservation existe ou non (messages dans le
     * désordre : l'annulation peut arriver avant commande.creee).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void retenirAnnulation(UUID commandeId, String motif) {
        jdbc.update("""
                INSERT INTO annulation_recue (commande_id, motif, recue_le) VALUES (?, ?, ?)
                ON CONFLICT (commande_id) DO NOTHING
                """, commandeId, motif, Timestamp.from(horloge.instant()));
    }

    /** Vrai si une annulation de cette commande a déjà été reçue. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean estAnnulee(UUID commandeId) {
        Boolean annulee = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM annulation_recue WHERE commande_id = ?)", Boolean.class, commandeId);
        return Boolean.TRUE.equals(annulee);
    }

    /** @return vrai si l'événement est nouveau (à traiter), faux s'il a déjà été traité */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean marquerTraite(UUID eventId, String type) {
        return jdbc.update("""
                INSERT INTO evenement_traite (event_id, type, traite_le) VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """, eventId, type, Timestamp.from(horloge.instant())) == 1;
    }
}

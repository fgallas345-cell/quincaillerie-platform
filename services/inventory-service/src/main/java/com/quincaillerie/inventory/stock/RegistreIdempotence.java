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

    /** @return vrai si l'événement est nouveau (à traiter), faux s'il a déjà été traité */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean marquerTraite(UUID eventId, String type) {
        return jdbc.update("""
                INSERT INTO evenement_traite (event_id, type, traite_le) VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """, eventId, type, Timestamp.from(horloge.instant())) == 1;
    }
}

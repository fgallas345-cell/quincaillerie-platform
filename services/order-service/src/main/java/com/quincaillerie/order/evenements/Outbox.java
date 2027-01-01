package com.quincaillerie.order.evenements;

import java.time.Clock;
import java.util.UUID;

import com.quincaillerie.order.web.FiltreCorrelationId;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Écrit un événement dans la table outbox, DANS la transaction en cours (ADR-0008).
 *
 * <p>{@code Propagation.MANDATORY} : appeler cette méthode hors d'une transaction est une
 * erreur immédiate. C'est toute la garantie de l'outbox : l'événement et la donnée sont
 * enregistrés ensemble, ou pas du tout. Sans transaction, on pourrait enregistrer l'un sans
 * l'autre sans s'en rendre compte.
 */
@Component
public class Outbox {

    private final MessageSortantRepository messages;
    private final JsonMapper json;
    private final Clock horloge;

    public Outbox(MessageSortantRepository messages, JsonMapper json, Clock horloge) {
        this.messages = messages;
        this.json = json;
        this.horloge = horloge;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enregistrer(String type, Object data) {
        enregistrer(type, data, correlationId());
    }

    /**
     * Avec un correlationId donné : celui de la commande, quand l'action ne vient ni d'une
     * requête ni d'un message (expiration planifiée), ou vient d'une autre requête (annulation).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enregistrer(String type, Object data, String correlationId) {
        var enveloppe = new Enveloppe(UUID.randomUUID(), type, 1, horloge.instant(), correlationId, data);
        messages.save(new MessageSortant(enveloppe.eventId(), type, json.writeValueAsString(enveloppe),
                enveloppe.occurredAt()));
    }

    /**
     * Le correlationId de la requête en cours (MDC). Sans requête HTTP (tâche planifiée,
     * consommation d'un message), et faute de mieux, un identifiant neuf : le contrat l'exige.
     */
    private static String correlationId() {
        String enCours = MDC.get(FiltreCorrelationId.CLE_MDC);
        return enCours != null ? enCours : UUID.randomUUID().toString();
    }
}

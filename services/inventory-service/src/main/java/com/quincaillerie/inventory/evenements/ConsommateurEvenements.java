package com.quincaillerie.inventory.evenements;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.quincaillerie.inventory.stock.Evenements.CommandeAnnulee;
import com.quincaillerie.inventory.stock.Evenements.CommandeConfirmee;
import com.quincaillerie.inventory.stock.Evenements.CommandeCreee;
import com.quincaillerie.inventory.stock.ServiceReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lit la file inventory-service.evenements et distribue chaque message selon son type.
 *
 * <p>Accusé de réception (ack) automatique : si la méthode se termine normalement, le message
 * est retiré de la file ; si elle lève une exception, il est relivré. La file quorum compte les
 * livraisons : au-delà de 4, le message part dans la file morte (ADR-0007).
 *
 * <p>Un message qui ne pourra JAMAIS être traité (illisible, type inconnu, champ obligatoire
 * absent) est rejeté sans nouvelle tentative : il va tout de suite dans la file morte, où il reste
 * visible, au lieu d'être relivré pour rien.
 */
@Component
public class ConsommateurEvenements {

    private static final Logger LOG = LoggerFactory.getLogger(ConsommateurEvenements.class);

    private final ServiceReservation reservation;
    private final JsonMapper json;

    public ConsommateurEvenements(ServiceReservation reservation, JsonMapper json) {
        this.reservation = reservation;
        this.json = json;
    }

    @RabbitListener(queues = "${inventory.file-evenements:inventory-service.evenements}")
    public void recevoir(Message message) {
        JsonNode enveloppe = lire(message);
        String type = enveloppe.path("type").asString();
        MDC.put(Correlation.CLE_MDC, enveloppe.path("correlationId").asString());
        try {
            UUID eventId = UUID.fromString(enveloppe.path("eventId").asString());
            LOG.atDebug().addKeyValue("type", type).addKeyValue("eventId", eventId).log("Événement reçu");
            switch (type) {
                case CommandeCreee.TYPE -> reservation.traiterCommandeCreee(eventId, commandeCreee(enveloppe));
                case CommandeConfirmee.TYPE -> reservation.traiterCommandeConfirmee(eventId, commandeConfirmee(enveloppe));
                case CommandeAnnulee.TYPE -> reservation.traiterCommandeAnnulee(eventId, commandeAnnulee(enveloppe));
                // produit.cree : étape 4.6.
                default -> throw new AmqpRejectAndDontRequeueException("Type d'événement non géré : " + type);
            }
        } catch (IllegalArgumentException | JacksonException e) {
            LOG.atError().addKeyValue("type", type).log("Événement invalide : envoyé dans la file morte", e);
            throw new AmqpRejectAndDontRequeueException("Événement invalide", e);
        } finally {
            MDC.remove(Correlation.CLE_MDC);
        }
    }

    private JsonNode lire(Message message) {
        try {
            return json.readTree(new String(message.getBody(), StandardCharsets.UTF_8));
        } catch (JacksonException e) {
            LOG.atError().log("Message illisible (pas du JSON) : envoyé dans la file morte", e);
            throw new AmqpRejectAndDontRequeueException("Message illisible", e);
        }
    }

    private CommandeConfirmee commandeConfirmee(JsonNode enveloppe) {
        CommandeConfirmee commande = json.treeToValue(enveloppe.path("data"), CommandeConfirmee.class);
        if (commande.commandeId() == null) {
            throw new IllegalArgumentException("commande.confirmee incomplet : " + enveloppe.path("data"));
        }
        return commande;
    }

    private CommandeAnnulee commandeAnnulee(JsonNode enveloppe) {
        CommandeAnnulee commande = json.treeToValue(enveloppe.path("data"), CommandeAnnulee.class);
        if (commande.commandeId() == null || commande.motif() == null || commande.motif().isBlank()) {
            throw new IllegalArgumentException("commande.annulee incomplet : " + enveloppe.path("data"));
        }
        return commande;
    }

    private CommandeCreee commandeCreee(JsonNode enveloppe) {
        CommandeCreee commande = json.treeToValue(enveloppe.path("data"), CommandeCreee.class);
        if (commande.commandeId() == null || commande.lignes() == null || commande.lignes().isEmpty()
                || commande.lignes().stream().anyMatch(l -> l.produitId() == null || l.quantite() < 1)) {
            throw new IllegalArgumentException("commande.creee incomplet : " + enveloppe.path("data"));
        }
        return commande;
    }
}

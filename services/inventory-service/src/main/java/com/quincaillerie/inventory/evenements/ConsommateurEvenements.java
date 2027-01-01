package com.quincaillerie.inventory.evenements;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.quincaillerie.inventory.stock.Evenements.CommandeAnnulee;
import com.quincaillerie.inventory.stock.Evenements.CommandeConfirmee;
import com.quincaillerie.inventory.stock.Evenements.CommandeCreee;
import com.quincaillerie.inventory.stock.Evenements.ProduitCree;
import com.quincaillerie.inventory.stock.ServiceStock;
import com.quincaillerie.inventory.stock.ServiceReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lit la file inventory-service.evenements et distribue chaque message selon son type.
 *
 * <p>Accusé de réception automatique : méthode terminée normalement, le message est retiré de la
 * file. Un échec passager (base indisponible...) est reporté : copie dans la file « .attente »,
 * nouvel essai 10 s plus tard, file morte après 5 tentatives (ADR-0010). Un message qui ne pourra
 * JAMAIS être traité (illisible, type inconnu, champ absent) va directement dans la file morte.
 * Filet de sécurité : si même le report échoue (RabbitMQ injoignable), le message est relivré, et
 * la file quorum l'envoie en file morte au-delà de 4 livraisons (ADR-0007).
 */
@Component
public class ConsommateurEvenements {

    private static final Logger LOG = LoggerFactory.getLogger(ConsommateurEvenements.class);

    private final ServiceReservation reservation;
    private final ServiceStock stock;
    private final JsonMapper json;
    private final NouvellesTentatives tentatives;
    private final String file;

    public ConsommateurEvenements(ServiceReservation reservation, ServiceStock stock, JsonMapper json,
                                  NouvellesTentatives tentatives,
                                  @Value("${inventory.file-evenements:inventory-service.evenements}") String file) {
        this.reservation = reservation;
        this.stock = stock;
        this.json = json;
        this.tentatives = tentatives;
        this.file = file;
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
                case ProduitCree.TYPE -> stock.creerArticle(eventId, produitCree(enveloppe));
                default -> throw new AmqpRejectAndDontRequeueException("Type d'événement non géré : " + type);
            }
        } catch (IllegalArgumentException | JacksonException e) {
            LOG.atError().addKeyValue("type", type).log("Événement invalide : envoyé dans la file morte", e);
            throw new AmqpRejectAndDontRequeueException("Événement invalide", e);
        } catch (AmqpRejectAndDontRequeueException e) {
            throw e;
        } catch (RuntimeException e) {
            // Échec passager (base indisponible, conflit persistant...) : nouvel essai espacé
            // (ADR-0010), pas une relivraison immédiate qui échouerait de la même façon.
            tentatives.reporter(message, file, e);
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

    private ProduitCree produitCree(JsonNode enveloppe) {
        ProduitCree produit = json.treeToValue(enveloppe.path("data"), ProduitCree.class);
        if (produit.produitId() == null || produit.reference() == null || produit.reference().isBlank()) {
            throw new IllegalArgumentException("produit.cree incomplet : " + enveloppe.path("data"));
        }
        return produit;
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

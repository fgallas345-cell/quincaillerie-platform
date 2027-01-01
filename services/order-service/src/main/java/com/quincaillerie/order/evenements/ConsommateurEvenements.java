package com.quincaillerie.order.evenements;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.quincaillerie.order.commande.application.SagaCommande;
import com.quincaillerie.order.evenements.EvenementsSaga.PaiementEchoue;
import com.quincaillerie.order.evenements.EvenementsSaga.PaiementReussi;
import com.quincaillerie.order.evenements.EvenementsSaga.StockRefuse;
import com.quincaillerie.order.evenements.EvenementsSaga.StockReserve;
import com.quincaillerie.order.web.FiltreCorrelationId;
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
 * Lit la file order-service.evenements (les réponses du stock et du paiement) et confie chaque
 * message à la saga.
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

    private final SagaCommande saga;
    private final JsonMapper json;
    private final NouvellesTentatives tentatives;
    private final String file;

    public ConsommateurEvenements(SagaCommande saga, JsonMapper json, NouvellesTentatives tentatives,
                                  @Value("${order.file-evenements:order-service.evenements}") String file) {
        this.saga = saga;
        this.json = json;
        this.tentatives = tentatives;
        this.file = file;
    }

    @RabbitListener(queues = "${order.file-evenements:order-service.evenements}")
    public void recevoir(Message message) {
        JsonNode enveloppe = lire(message);
        String type = enveloppe.path("type").asString();
        // Le correlationId de la commande, repris du message : les logs de ce traitement et les
        // messages publiés en réponse (Outbox le lit ici) portent le même identifiant.
        MDC.put(FiltreCorrelationId.CLE_MDC, enveloppe.path("correlationId").asString());
        try {
            UUID eventId = UUID.fromString(enveloppe.path("eventId").asString());
            LOG.atDebug().addKeyValue("type", type).addKeyValue("eventId", eventId).log("Événement reçu");
            JsonNode data = enveloppe.path("data");
            switch (type) {
                case StockReserve.TYPE -> {
                    var evenement = json.treeToValue(data, StockReserve.class);
                    exiger(evenement.commandeId() != null && evenement.reservationId() != null, data);
                    saga.stockReserve(eventId, evenement);
                }
                case StockRefuse.TYPE -> {
                    var evenement = json.treeToValue(data, StockRefuse.class);
                    exiger(evenement.commandeId() != null, data);
                    saga.stockRefuse(eventId, evenement);
                }
                case PaiementReussi.TYPE -> {
                    var evenement = json.treeToValue(data, PaiementReussi.class);
                    exiger(evenement.commandeId() != null && evenement.paiementId() != null, data);
                    saga.paiementReussi(eventId, evenement);
                }
                case PaiementEchoue.TYPE -> {
                    var evenement = json.treeToValue(data, PaiementEchoue.class);
                    exiger(evenement.commandeId() != null && evenement.motif() != null
                            && !evenement.motif().isBlank(), data);
                    saga.paiementEchoue(eventId, evenement);
                }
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
            MDC.remove(FiltreCorrelationId.CLE_MDC);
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

    private static void exiger(boolean complet, JsonNode data) {
        if (!complet) {
            throw new IllegalArgumentException("Champ obligatoire absent : " + data);
        }
    }
}

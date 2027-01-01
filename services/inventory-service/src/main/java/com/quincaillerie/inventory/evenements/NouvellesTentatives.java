package com.quincaillerie.inventory.evenements;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Nouvelles tentatives ESPACÉES (ADR-0010) : un message en échec passager (base arrêtée...) est
 * mis de côté dans la file « .attente », que RabbitMQ lui renvoie après son délai (10 s), au lieu
 * d'être relivré aussitôt. Après {@code messagerie.tentatives-max} tentatives, il part dans la
 * file morte.
 *
 * <p>Pendant l'attente, le consommateur reste libre pour les autres messages, et le message
 * survit à un redémarrage du service (il est dans RabbitMQ, pas en mémoire).
 */
@Component
public class NouvellesTentatives {

    /** En-tête du message : le nombre de tentatives déjà reportées. */
    static final String EN_TETE = "tentative";
    private static final Logger LOG = LoggerFactory.getLogger(NouvellesTentatives.class);
    private static final long DELAI_CONFIRMATION_MS = 5_000;

    private final RabbitTemplate rabbit;
    private final int tentativesMax;

    public NouvellesTentatives(RabbitTemplate rabbit, @Value("${messagerie.tentatives-max:5}") int tentativesMax) {
        this.rabbit = rabbit;
        this.tentativesMax = tentativesMax;
    }

    /**
     * Reporte le message : copie dans « file.attente » avec une tentative de plus, et attend
     * l'accusé de réception de RabbitMQ. L'appelant termine ensuite normalement : l'original est
     * retiré de la file (la copie existe déjà, rien n'est perdu ; un doublon éventuel est absorbé
     * par l'idempotence).
     *
     * @throws AmqpRejectAndDontRequeueException si les tentatives sont épuisées : file morte
     * @throws org.springframework.amqp.AmqpException si RabbitMQ ne répond pas : le message est
     *         alors remis dans sa file tout de suite (filet de sécurité : x-delivery-limit)
     */
    public void reporter(Message message, String file, RuntimeException cause) {
        int faites = tentativesFaites(message);
        if (faites >= tentativesMax) {
            LOG.atError().addKeyValue("tentatives", faites)
                    .log("Échec après toutes les tentatives : message envoyé dans la file morte", cause);
            throw new AmqpRejectAndDontRequeueException("Échec après " + faites + " tentatives", cause);
        }
        Message copie = MessageBuilder.fromMessage(message)
                .setHeader(EN_TETE, faites + 1)
                // Le mode reçu n'est pas recopié pour l'envoi : persistant, comme tous nos messages.
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();
        rabbit.invoke(operations -> {
            // Exchange par défaut : la clé de routage est le nom de la file.
            operations.send("", file + ".attente", copie);
            operations.waitForConfirmsOrDie(DELAI_CONFIRMATION_MS);
            return null;
        });
        LOG.atWarn().addKeyValue("tentative", faites + 1).addKeyValue("tentativesMax", tentativesMax)
                .addKeyValue("cause", cause.toString())
                .log("Échec passager : nouvel essai après le délai de la file d'attente");
    }

    static int tentativesFaites(Message message) {
        Object valeur = message.getMessageProperties().getHeaders().get(EN_TETE);
        return valeur instanceof Number nombre ? nombre.intValue() : 0;
    }
}

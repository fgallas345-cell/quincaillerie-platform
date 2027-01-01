package com.quincaillerie.order.evenements;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import com.quincaillerie.order.web.FiltreCorrelationId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publie les événements en attente dans l'outbox vers RabbitMQ (ADR-0008).
 *
 * <ul>
 *   <li>Toutes les 500 ms (réglable : {@code outbox.intervalle}), un lot de 100 messages au
 *       plus, dans l'ordre d'écriture.</li>
 *   <li>Un message n'est marqué publié qu'après l'accusé de réception de RabbitMQ (publisher
 *       confirm) : RabbitMQ a enregistré le message, il ne peut plus être perdu.</li>
 *   <li>Au premier échec, on s'arrête pour ce tour : les messages partent dans l'ordre, un
 *       événement ne peut pas en doubler un autre resté bloqué.</li>
 *   <li>Aucune transaction ouverte pendant l'envoi réseau : chaque message est marqué publié
 *       dans sa propre petite transaction. Si le service tombe entre l'envoi et le marquage, le
 *       message repartira au redémarrage : c'est le doublon assumé de l'ADR-0008, absorbé par
 *       l'idempotence des consommateurs.</li>
 * </ul>
 */
@Component
public class RelaisOutbox {

    private static final Logger LOG = LoggerFactory.getLogger(RelaisOutbox.class);

    /** L'exchange unique des événements (cahier des charges). */
    static final String EXCHANGE = "commerce.events";
    private static final int TAILLE_LOT = 100;
    private static final long DELAI_CONFIRMATION_MS = 5_000;

    private final MessageSortantRepository messages;
    private final RabbitTemplate rabbit;
    private final JsonMapper json;
    private final Clock horloge;
    /** Vrai pendant une panne : un seul avertissement par panne, pas un toutes les 500 ms. */
    private final AtomicBoolean enPanne = new AtomicBoolean(false);

    public RelaisOutbox(MessageSortantRepository messages, RabbitTemplate rabbit, JsonMapper json, Clock horloge) {
        this.messages = messages;
        this.rabbit = rabbit;
        this.json = json;
        this.horloge = horloge;
    }

    @Scheduled(fixedDelayString = "${outbox.intervalle:500ms}")
    public void publierEnAttente() {
        List<MessageSortant> lot = messages.findByPublieLeIsNullOrderByNumeroAsc(Limit.of(TAILLE_LOT));
        int publies = 0;
        for (MessageSortant message : lot) {
            String correlationId = json.readTree(message.getContenu()).path("correlationId").asString();
            MDC.put(FiltreCorrelationId.CLE_MDC, correlationId);
            try {
                publier(message, correlationId);
                message.marquerPublie(horloge.instant());
                messages.save(message);
                publies++;
            } catch (AmqpException e) {
                message.noterEchec(NestedExceptionUtils.getMostSpecificCause(e).toString());
                messages.save(message);
                if (enPanne.compareAndSet(false, true)) {
                    LOG.atWarn().addKeyValue("cause", NestedExceptionUtils.getMostSpecificCause(e).toString())
                            .log("RabbitMQ injoignable : les événements attendent dans l'outbox");
                }
                return;
            } finally {
                MDC.remove(FiltreCorrelationId.CLE_MDC);
            }
        }
        if (publies > 0 && enPanne.compareAndSet(true, false)) {
            LOG.atInfo().addKeyValue("publies", publies).log("RabbitMQ de nouveau joignable : envoi repris");
        }
    }

    private void publier(MessageSortant message, String correlationId) {
        Message amqp = MessageBuilder.withBody(message.getContenu().getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                // Persistant : RabbitMQ l'écrit sur disque, il survit à un redémarrage.
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(message.getId().toString())
                .setType(message.getType())
                .setCorrelationId(correlationId)
                .build();
        rabbit.invoke(operations -> {
            operations.send(EXCHANGE, message.getType(), amqp);
            // Attend l'accusé de réception ; lève une exception s'il est négatif ou en retard.
            operations.waitForConfirmsOrDie(DELAI_CONFIRMATION_MS);
            return null;
        });
    }
}

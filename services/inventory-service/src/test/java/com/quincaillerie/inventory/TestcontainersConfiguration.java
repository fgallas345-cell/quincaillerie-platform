package com.quincaillerie.inventory;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Un vrai PostgreSQL et un vrai RabbitMQ pour les tests, mêmes images qu'en local.
 *
 * <p>Topologie de test : la file d'inventory-service reproduit celle de
 * infra/rabbitmq/definitions.json (quorum, 4 livraisons au plus, file morte), pour tester le vrai
 * comportement. En production, c'est definitions.json qui la crée (ADR-0007), pas l'application.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String FILE_INVENTORY = "inventory-service.evenements";
    public static final String FILE_MORTE = "inventory-service.evenements.dlq";
    /** File d'attente des nouvelles tentatives (ADR-0010). */
    public static final String FILE_ATTENTE = "inventory-service.evenements.attente";
    /** 500 ms au lieu des 10 s de definitions.json : même mécanisme, tests rapides. */
    public static final int DELAI_ATTENTE_MS = 500;
    /** File de test : reçoit les réponses du service (stock.reserve, stock.refuse). */
    public static final String FILE_REPONSES = "test.reponses-du-stock";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18.7-alpine");
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitmq() {
        return new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");
    }

    @Bean
    Declarables topologieDeTest() {
        var evenements = new TopicExchange("commerce.events", true, false);
        var lettresMortes = new DirectExchange("commerce.events.dlx", true, false);
        Queue file = QueueBuilder.durable(FILE_INVENTORY).quorum()
                .deliveryLimit(4)
                .deadLetterExchange("commerce.events.dlx")
                .deadLetterRoutingKey(FILE_MORTE)
                .build();
        Queue fileMorte = QueueBuilder.durable(FILE_MORTE).quorum().build();
        Queue fileAttente = QueueBuilder.durable(FILE_ATTENTE).quorum()
                .ttl(DELAI_ATTENTE_MS)
                .deadLetterExchange("")
                .deadLetterRoutingKey(FILE_INVENTORY)
                .build();
        Queue reponses = QueueBuilder.durable(FILE_REPONSES).quorum().build();
        return new Declarables(evenements, lettresMortes, file, fileMorte, fileAttente, reponses,
                lier(file, evenements, "produit.cree"),
                lier(file, evenements, "commande.creee"),
                lier(file, evenements, "commande.confirmee"),
                lier(file, evenements, "commande.annulee"),
                BindingBuilder.bind(fileMorte).to(lettresMortes).with(FILE_MORTE),
                lier(reponses, evenements, "stock.*"));
    }

    private static Binding lier(Queue file, TopicExchange exchange, String cle) {
        return BindingBuilder.bind(file).to(exchange).with(cle);
    }
}

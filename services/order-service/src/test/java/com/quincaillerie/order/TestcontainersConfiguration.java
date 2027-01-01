package com.quincaillerie.order;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Démarre un vrai PostgreSQL et un vrai RabbitMQ dans Docker pour les tests.
 *
 * <p>{@code @ServiceConnection} transmet automatiquement adresses, utilisateurs et mots de
 * passe des conteneurs à Spring : aucune propriété à écrire. Mêmes images qu'en local
 * (infra/docker-compose.yml), pour tester exactement ce qui tourne.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    /** File de test qui reçoit TOUS les événements publiés, pour les lire dans les tests. */
    public static final String FILE_DE_TEST = "test.tous-les-evenements";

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

    /**
     * Topologie minimale, pour les tests seulement : l'exchange des événements et une file qui
     * reçoit tout (« # » : n'importe quelle clé de routage). En local et en production, la
     * topologie vient de infra/rabbitmq/definitions.json (ADR-0007) : l'application ne déclare
     * rien elle-même. Ici, RabbitAdmin (créé par Spring Boot) déclare ces objets au démarrage.
     */
    @Bean
    Declarables topologieDeTest() {
        var exchange = new TopicExchange("commerce.events", true, false);
        // Quorum, comme les vraies files : RabbitMQ 4 refuse les files non durables et non
        // exclusives (« transient_nonexcl_queues is deprecated »).
        Queue file = QueueBuilder.durable(FILE_DE_TEST).quorum().build();
        Binding tout = BindingBuilder.bind(file).to(exchange).with("#");
        return new Declarables(exchange, file, tout);
    }
}

package com.quincaillerie.order;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Démarre un vrai PostgreSQL dans Docker pour les tests.
 *
 * <p>{@code @ServiceConnection} transmet automatiquement l'URL, l'utilisateur et le mot de
 * passe du conteneur à Spring : aucune propriété à écrire. Même image qu'en local
 * (infra/docker-compose.yml), pour tester exactement ce qui tourne.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:18.7-alpine");
    }
}

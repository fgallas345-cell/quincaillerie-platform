package com.quincaillerie.inventory.config;

import java.time.Clock;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * L'heure courante est un composant injecté, pas un appel direct à {@code Instant.now()} :
 * un test peut ainsi fixer l'heure (par exemple pour l'expiration à 15 minutes du lot 4).
 */
@Configuration(proxyBeanMethods = false)
public class HorlogeConfig {

    /**
     * Horloge UTC qui avance par microsecondes. Java mesure en nanosecondes, PostgreSQL
     * stocke en microsecondes et arrondit : sans ce réglage, une date renvoyée juste après
     * la création (…171205700Z) différerait de la même date relue en base (…171206Z).
     */
    @Bean
    Clock horloge() {
        return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
    }
}

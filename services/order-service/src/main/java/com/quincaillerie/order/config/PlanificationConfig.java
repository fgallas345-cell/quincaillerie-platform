package com.quincaillerie.order.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Active les tâches planifiées (@Scheduled) : le relais de l'outbox, et plus tard l'expiration
 * des commandes impayées (15 minutes, EF-09).
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class PlanificationConfig {
}

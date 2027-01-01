package com.quincaillerie.inventory.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Active les tâches planifiées (@Scheduled) : le relais de l'outbox.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class PlanificationConfig {
}

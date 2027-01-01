package com.quincaillerie.inventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Point d'entrée d'inventory-service : le stock et les réservations. Il ne parle aux autres
 * services que par événements (RabbitMQ) : aucun appel HTTP entrant ni sortant pour la saga.
 */
@SpringBootApplication
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}

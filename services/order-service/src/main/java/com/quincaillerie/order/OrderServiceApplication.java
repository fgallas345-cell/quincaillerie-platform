package com.quincaillerie.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Point d'entrée d'order-service : commandes, saga et livraison.
 */
@SpringBootApplication
// Active les classes @ConfigurationProperties (ProprietesCatalogue...) du projet.
@ConfigurationPropertiesScan
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}

package com.quincaillerie.order;

import com.quincaillerie.order.catalogue.Catalogue;
import com.quincaillerie.order.catalogue.CatalogueEnMemoire;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Remplace le vrai catalogue (appel HTTP) par la doublure en mémoire, pour les tests de la
 * commande. {@code @Primary} : quand Spring doit injecter un {@link Catalogue}, il prend
 * celui-ci plutôt que {@code CatalogueHttp}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class CatalogueDeTestConfiguration {

    @Bean
    @Primary
    Catalogue catalogueEnMemoire() {
        return new CatalogueEnMemoire();
    }
}

package com.quincaillerie.order.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Informations générales de la documentation OpenAPI (cahier des charges : chaque service
 * publie sa documentation OpenAPI). Le détail des routes est lu dans les annotations du
 * contrôleur : la documentation ne peut pas diverger du code.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI descriptionOrderService() {
        return new OpenAPI().info(new Info()
                .title("order-service")
                .version("v1")
                .description("Commandes de la quincaillerie : création, suivi, livraison. "
                        + "Les erreurs suivent le format Problem Details (RFC 9457)."));
    }

    /**
     * PROVISOIRE (jusqu'au lot 5) : l'en-tête X-Client-Id est lu par ClientCourant, pas par
     * les méthodes du contrôleur ; springdoc ne peut donc pas le voir seul. On le déclare
     * sur chaque opération. Au lot 5, il sera remplacé par le schéma de sécurité JWT.
     */
    @Bean
    OperationCustomizer enTeteClientProvisoire() {
        return (operation, methode) -> operation.addParametersItem(new HeaderParameter()
                .name("X-Client-Id")
                .required(true)
                .description("PROVISOIRE : identifiant du client, remplacé par le JWT au lot 5.")
                .schema(new StringSchema().maxLength(64).example("awa")));
    }
}

package com.quincaillerie.inventory.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Documentation OpenAPI (cahier des charges : chaque service publie la sienne). Le détail des
 * routes est lu dans les annotations du contrôleur : elle ne peut pas diverger du code.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    @Bean
    OpenAPI descriptionInventoryService() {
        return new OpenAPI().info(new Info()
                .title("inventory-service")
                .version("v1")
                .description("Stock de la quincaillerie : consultation, ajustements tracés, seuils d'alerte. "
                        + "Les erreurs suivent le format Problem Details (RFC 9457)."));
    }

    /**
     * PROVISOIRE (jusqu'au lot 5) : les en-têtes X-Role et X-Utilisateur-Id sont lus par
     * GerantCourant, pas par les méthodes du contrôleur ; on les déclare sur chaque opération.
     */
    @Bean
    OperationCustomizer enTetesGerantProvisoires() {
        return (operation, methode) -> operation
                .addParametersItem(new HeaderParameter().name("X-Role").required(true)
                        .description("PROVISOIRE : rôle de l'appelant, remplacé par le JWT au lot 5.")
                        .schema(new StringSchema()._enum(java.util.List.of("GERANT"))))
                .addParametersItem(new HeaderParameter().name("X-Utilisateur-Id").required(true)
                        .description("PROVISOIRE : identifiant du gérant (auteur des mouvements), remplacé par le JWT au lot 5.")
                        .schema(new StringSchema().maxLength(64).example("gerant-awa")));
    }
}

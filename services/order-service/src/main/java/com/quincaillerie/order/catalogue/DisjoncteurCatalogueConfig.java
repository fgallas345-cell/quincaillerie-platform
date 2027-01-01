package com.quincaillerie.order.catalogue;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

/**
 * Le disjoncteur de l'appel au catalogue, comme celui d'un tableau électrique :
 *
 * <ul>
 *   <li><b>fermé</b> (normal) : les appels passent ; il compte les échecs ;</li>
 *   <li><b>ouvert</b> : trop d'échecs ; plus aucun appel, réponse 503 immédiate, au lieu
 *       d'attendre 2 s à chaque commande face à un catalogue qui ne répond plus ;</li>
 *   <li><b>demi-ouvert</b> : après un délai, quelques appels d'essai ; s'ils réussissent,
 *       il se referme, sinon il se rouvre.</li>
 * </ul>
 *
 * <p>Un bean Spring (et non un champ caché dans le client) : un seul disjoncteur pour toute
 * l'application, et les tests peuvent le remettre à zéro entre deux cas.
 */
@Configuration(proxyBeanMethods = false)
public class DisjoncteurCatalogueConfig {

    private static final Logger LOG = LoggerFactory.getLogger(DisjoncteurCatalogueConfig.class);

    @Bean
    CircuitBreaker disjoncteurCatalogue(ProprietesCatalogue proprietes) {
        return creer(proprietes.disjoncteur());
    }

    /** Fabrique publique : utilisée par le bean ci-dessus et par les tests sans Spring. */
    public static CircuitBreaker creer(ProprietesCatalogue.Disjoncteur reglages) {
        var config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(reglages.fenetre())
                .minimumNumberOfCalls(reglages.appelsMinimum())
                .failureRateThreshold(reglages.tauxEchec())
                .waitDurationInOpenState(reglages.dureeOuvert())
                .permittedNumberOfCallsInHalfOpenState(reglages.appelsEssai())
                // Seules les vraies pannes du catalogue comptent comme des échecs : injoignable,
                // délai dépassé, erreur 5xx. Une 4xx est un bug de NOTRE côté : elle ne doit
                // pas couper l'accès à un catalogue qui fonctionne.
                .recordExceptions(ResourceAccessException.class, HttpServerErrorException.class)
                .build();
        var disjoncteur = CircuitBreaker.of("catalogue", config);
        // Chaque changement d'état est journalisé : c'est l'information qu'on cherche quand
        // les commandes se mettent à répondre 503.
        disjoncteur.getEventPublisher().onStateTransition(evenement -> LOG.atWarn()
                .addKeyValue("transition", evenement.getStateTransition().toString())
                .log("Disjoncteur du catalogue : {}", evenement.getStateTransition()));
        return disjoncteur;
    }
}

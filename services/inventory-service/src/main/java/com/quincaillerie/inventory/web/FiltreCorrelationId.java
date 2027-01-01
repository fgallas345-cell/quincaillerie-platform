package com.quincaillerie.inventory.web;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.quincaillerie.inventory.evenements.Correlation;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Donne à chaque requête un identifiant de corrélation, présent dans tous ses logs.
 *
 * <p>Si l'appelant (la Gateway, le back-office) envoie déjà {@code X-Correlation-Id},
 * on le garde : c'est ce qui permet de suivre une commande d'un service à l'autre.
 * Sinon, on en crée un. Il est renvoyé dans la réponse, pour qu'un client qui signale
 * une erreur puisse le donner au support.
 *
 * <p>Premier filtre exécuté ({@link Ordered#HIGHEST_PRECEDENCE}) : même les logs des
 * autres filtres portent l'identifiant.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltreCorrelationId extends OncePerRequestFilter {

    public static final String EN_TETE = "X-Correlation-Id";
    /** La même clé que pour les messages reçus : une seule recherche dans les logs. */
    public static final String CLE_MDC = Correlation.CLE_MDC;

    // On n'accepte pas n'importe quoi venant de l'extérieur : une valeur libre pourrait
    // injecter de fausses lignes dans les logs ou les faire exploser en taille.
    private static final Pattern FORMAT_VALIDE = Pattern.compile("^[A-Za-z0-9-]{8,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest requete, HttpServletResponse reponse, FilterChain suite)
            throws ServletException, IOException {
        String recu = requete.getHeader(EN_TETE);
        String correlationId = recu != null && FORMAT_VALIDE.matcher(recu).matches()
                ? recu
                : UUID.randomUUID().toString();

        MDC.put(CLE_MDC, correlationId);
        reponse.setHeader(EN_TETE, correlationId);
        try {
            suite.doFilter(requete, reponse);
        } finally {
            // Tomcat réutilise ses threads : sans ce nettoyage, la requête suivante
            // traitée par ce thread hériterait de l'identifiant de celle-ci.
            MDC.remove(CLE_MDC);
        }
    }
}

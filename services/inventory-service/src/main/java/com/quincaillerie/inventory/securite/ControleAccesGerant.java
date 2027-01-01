package com.quincaillerie.inventory.securite;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Contrôle d'accès AVANT tout le reste pour les routes /api/v1/stocks : un appelant non identifié
 * reçoit 401 même si son corps de requête est invalide, au lieu d'un 400 qui lui détaillerait les
 * règles de validation. (La validation du corps a lieu avant l'appel de la méthode du contrôleur ;
 * un intercepteur passe avant elle.) Au lot 5, Spring Security prendra cette place.
 */
@Configuration(proxyBeanMethods = false)
public class ControleAccesGerant implements WebMvcConfigurer {

    private final GerantCourant gerant;

    public ControleAccesGerant(GerantCourant gerant) {
        this.gerant = gerant;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registre) {
        registre.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest requete, HttpServletResponse reponse, Object cible) {
                // Lève 401 ou 403 (Problem Details, par GestionnaireErreurs) si ce n'est pas le gérant.
                gerant.exiger();
                return true;
            }
        }).addPathPatterns("/api/v1/stocks", "/api/v1/stocks/**");
    }
}

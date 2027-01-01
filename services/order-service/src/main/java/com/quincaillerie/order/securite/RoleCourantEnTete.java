package com.quincaillerie.order.securite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * PROVISOIRE (lots 1 à 4) : l'appelant déclare son rôle dans l'en-tête {@code X-Role}.
 *
 * <p>Ce n'est PAS de la sécurité : n'importe qui peut écrire « GERANT ». Ça permet de coder et
 * de tester les règles d'accès dès maintenant ; au lot 5, le rôle vient du JWT vérifié.
 */
@Component
public class RoleCourantEnTete implements RoleCourant {

    static final String EN_TETE = "X-Role";

    private final HttpServletRequest requete;

    public RoleCourantEnTete(HttpServletRequest requete) {
        this.requete = requete;
    }

    @Override
    public boolean estGerant() {
        return "GERANT".equals(requete.getHeader(EN_TETE));
    }
}

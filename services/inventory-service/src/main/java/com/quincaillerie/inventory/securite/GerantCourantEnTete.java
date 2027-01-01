package com.quincaillerie.inventory.securite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * PROVISOIRE (lots 1 à 4) : rôle et identité déclarés dans les en-têtes {@code X-Role} et
 * {@code X-Utilisateur-Id}, comme dans les autres services. Ce n'est PAS de la sécurité :
 * n'importe qui peut les écrire. Au lot 5, le JWT vérifié les remplace, sans changer les routes.
 */
@Component
public class GerantCourantEnTete implements GerantCourant {

    static final String EN_TETE_ROLE = "X-Role";
    static final String EN_TETE_UTILISATEUR = "X-Utilisateur-Id";
    private static final int LONGUEUR_MAX = 64;

    private final HttpServletRequest requete;

    public GerantCourantEnTete(HttpServletRequest requete) {
        this.requete = requete;
    }

    @Override
    public String exiger() {
        String role = requete.getHeader(EN_TETE_ROLE);
        String utilisateur = requete.getHeader(EN_TETE_UTILISATEUR);
        if (role == null || utilisateur == null || utilisateur.isBlank() || utilisateur.length() > LONGUEUR_MAX) {
            throw new NonAuthentifieException();
        }
        if (!"GERANT".equals(role)) {
            throw new AccesRefuseException();
        }
        return utilisateur.strip();
    }
}

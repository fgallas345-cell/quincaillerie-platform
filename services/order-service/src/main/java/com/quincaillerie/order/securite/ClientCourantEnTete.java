package com.quincaillerie.order.securite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * PROVISOIRE (lots 1 à 4) : le client se déclare lui-même dans l'en-tête {@code X-Client-Id}.
 *
 * <p>Ce n'est PAS de la sécurité : n'importe qui peut écrire n'importe quel identifiant.
 * Ça permet seulement de coder et de tester le contrôle du propriétaire dès maintenant.
 * Au lot 5, cette classe est remplacée par une lecture du JWT.
 */
@Component
public class ClientCourantEnTete implements ClientCourant {

    static final String EN_TETE = "X-Client-Id";
    private static final int LONGUEUR_MAX = 64;

    // Spring injecte un proxy : chaque appel lit la requête HTTP en cours, même si
    // ce composant est un singleton partagé entre toutes les requêtes.
    private final HttpServletRequest requete;

    public ClientCourantEnTete(HttpServletRequest requete) {
        this.requete = requete;
    }

    @Override
    public String identifiant() {
        String valeur = requete.getHeader(EN_TETE);
        if (valeur == null || valeur.isBlank() || valeur.length() > LONGUEUR_MAX) {
            throw new ClientNonIdentifieException();
        }
        return valeur.strip();
    }
}

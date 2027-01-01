package com.quincaillerie.order.commande.application;

import java.io.Serial;

import java.util.List;
import java.util.UUID;

import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 400. Un ou plusieurs produits n'existent pas ou sont désactivés (EF-02).
 * La liste complète est renvoyée, pour que l'interface puisse tout corriger en une fois.
 */
public class ProduitsIndisponiblesException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ProduitsIndisponiblesException(List<UUID> inconnus, List<UUID> desactives) {
        super(HttpStatus.BAD_REQUEST, probleme(inconnus, desactives), null);
    }

    private static ProblemDetail probleme(List<UUID> inconnus, List<UUID> desactives) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Certains produits ne peuvent pas être commandés.");
        probleme.setType(TypesProbleme.PRODUITS_INDISPONIBLES);
        probleme.setTitle("Produits indisponibles");
        // Champs supplémentaires autorisés par la RFC 9457 (« extension members »).
        probleme.setProperty("produitsInconnus", inconnus);
        probleme.setProperty("produitsDesactives", desactives);
        return probleme;
    }
}

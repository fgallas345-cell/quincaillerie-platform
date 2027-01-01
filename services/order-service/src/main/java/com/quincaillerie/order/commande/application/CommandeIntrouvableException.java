package com.quincaillerie.order.commande.application;

import java.io.Serial;

import java.util.UUID;

import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 404. Levée aussi quand la commande existe mais appartient à un autre client : répondre
 * 403 révélerait qu'elle existe (cahier des charges, R-10).
 */
public class CommandeIntrouvableException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CommandeIntrouvableException(UUID id) {
        super(HttpStatus.NOT_FOUND, probleme(id), null);
    }

    private static ProblemDetail probleme(UUID id) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "Aucune commande " + id + " pour ce client.");
        probleme.setType(TypesProbleme.COMMANDE_INTROUVABLE);
        probleme.setTitle("Commande introuvable");
        return probleme;
    }
}

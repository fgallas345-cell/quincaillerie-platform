package com.quincaillerie.order.commande.application;

import java.io.Serial;

import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 409. La clé d'idempotence a déjà servi à une commande différente. Le client a un bug :
 * il doit générer une nouvelle clé pour chaque nouvelle commande.
 */
public class CleIdempotenceReutiliseeException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CleIdempotenceReutiliseeException() {
        super(HttpStatus.CONFLICT, probleme(), null);
    }

    private static ProblemDetail probleme() {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Cette Idempotency-Key a déjà été utilisée pour une commande différente.");
        probleme.setType(TypesProbleme.CLE_IDEMPOTENCE_REUTILISEE);
        probleme.setTitle("Clé d'idempotence réutilisée");
        return probleme;
    }
}

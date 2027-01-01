package com.quincaillerie.inventory.securite;

import java.io.Serial;

import com.quincaillerie.inventory.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 403 : on sait qui appelle, mais ce n'est pas le gérant. */
public class AccesRefuseException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public AccesRefuseException() {
        super(HttpStatus.FORBIDDEN, probleme(), null);
    }

    private static ProblemDetail probleme() {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Réservé au gérant.");
        probleme.setType(TypesProbleme.ACCES_REFUSE);
        probleme.setTitle("Accès refusé");
        return probleme;
    }
}

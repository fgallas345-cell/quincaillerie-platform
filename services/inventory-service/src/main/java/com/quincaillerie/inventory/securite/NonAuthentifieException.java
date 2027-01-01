package com.quincaillerie.inventory.securite;

import java.io.Serial;

import com.quincaillerie.inventory.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 401 : on ne sait pas qui appelle. */
public class NonAuthentifieException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public NonAuthentifieException() {
        super(HttpStatus.UNAUTHORIZED, probleme(), null);
    }

    private static ProblemDetail probleme() {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Les en-têtes X-Role et X-Utilisateur-Id sont obligatoires.");
        probleme.setType(TypesProbleme.NON_AUTHENTIFIE);
        probleme.setTitle("Non authentifié");
        return probleme;
    }
}

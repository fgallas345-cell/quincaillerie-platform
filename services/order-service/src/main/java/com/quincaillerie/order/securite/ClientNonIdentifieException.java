package com.quincaillerie.order.securite;

import java.io.Serial;

import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Le client n'est pas identifié : réponse 401 au format Problem Details (RFC 9457).
 *
 * <p>Hériter de {@link ErrorResponseException} suffit : Spring transforme l'exception en
 * réponse HTTP avec le bon statut et un corps JSON standard, sans code en plus.
 */
public class ClientNonIdentifieException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ClientNonIdentifieException() {
        super(HttpStatus.UNAUTHORIZED, probleme(), null);
    }

    private static ProblemDetail probleme() {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "L'en-tête X-Client-Id est obligatoire (64 caractères au plus).");
        probleme.setType(TypesProbleme.CLIENT_NON_IDENTIFIE);
        probleme.setTitle("Client non identifié");
        return probleme;
    }
}

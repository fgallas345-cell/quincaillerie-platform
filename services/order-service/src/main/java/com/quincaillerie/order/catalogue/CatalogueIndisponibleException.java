package com.quincaillerie.order.catalogue;

import java.io.Serial;

import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 503 : catalog-service ne répond pas (arrêté, trop lent, en erreur). Aucune commande n'est
 * créée : sans prix fiable, on ne peut pas en créer une (cahier des charges, R-08).
 *
 * <p>L'en-tête {@code Retry-After} indique au client quand réessayer. Comme la requête porte
 * une Idempotency-Key, la réessayer ne crée jamais de doublon.
 *
 * <p>La raison technique (délai dépassé, connexion refusée...) reste dans la cause et dans
 * les logs, jamais dans la réponse : le client n'a pas à connaître notre architecture.
 */
// final : le constructeur appelle getHeaders() ; sans sous-classe possible, cet appel est sûr
// (avertissement « this-escape » du compilateur).
public final class CatalogueIndisponibleException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Secondes conseillées avant de réessayer. */
    static final int REESSAYER_APRES = 5;

    public CatalogueIndisponibleException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, probleme(), cause);
        getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(REESSAYER_APRES));
    }

    private static ProblemDetail probleme() {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Le catalogue est momentanément indisponible : la commande n'a pas été créée. "
                        + "Réessayez dans quelques secondes avec la même Idempotency-Key.");
        probleme.setType(TypesProbleme.CATALOGUE_INDISPONIBLE);
        probleme.setTitle("Catalogue indisponible");
        return probleme;
    }
}

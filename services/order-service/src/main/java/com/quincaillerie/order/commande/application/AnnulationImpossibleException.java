package com.quincaillerie.order.commande.application;

import java.io.Serial;
import java.util.UUID;

import com.quincaillerie.order.commande.domaine.StatutCommande;
import com.quincaillerie.order.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 409 : la commande n'est plus annulable (déjà payée, déjà annulée...). Conflit d'état du
 * cahier des charges. Le statut actuel est renvoyé : l'interface peut rafraîchir l'affichage.
 */
public class AnnulationImpossibleException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public AnnulationImpossibleException(UUID id, StatutCommande statut) {
        super(HttpStatus.CONFLICT, probleme(id, statut), null);
    }

    private static ProblemDetail probleme(UUID id, StatutCommande statut) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "La commande " + id + " est " + statut + " : elle ne peut être annulée qu'avant le paiement.");
        probleme.setType(TypesProbleme.ANNULATION_IMPOSSIBLE);
        probleme.setTitle("Annulation impossible");
        probleme.setProperty("statut", statut);
        return probleme;
    }
}

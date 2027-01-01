package com.quincaillerie.inventory.stock;

import java.io.Serial;
import java.util.UUID;

import com.quincaillerie.inventory.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** 404 : aucun stock pour ce produit (produit inconnu, ou pas encore créé dans l'inventaire). */
public class ArticleIntrouvableException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ArticleIntrouvableException(UUID produitId) {
        super(HttpStatus.NOT_FOUND, probleme(produitId), null);
    }

    private static ProblemDetail probleme(UUID produitId) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "Aucun stock pour le produit " + produitId + ".");
        probleme.setType(TypesProbleme.ARTICLE_INTROUVABLE);
        probleme.setTitle("Article introuvable");
        return probleme;
    }
}

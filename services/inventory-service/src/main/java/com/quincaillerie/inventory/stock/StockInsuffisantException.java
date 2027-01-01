package com.quincaillerie.inventory.stock;

import java.io.Serial;

import com.quincaillerie.inventory.commun.TypesProbleme;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * 409 : l'ajustement ferait passer le stock physique sous ce qui est déjà réservé pour des
 * commandes. On promettrait des articles qui n'existent plus. Les quantités actuelles sont
 * renvoyées : le gérant voit tout de suite ce qui est possible.
 */
public class StockInsuffisantException extends ErrorResponseException {

    @Serial
    private static final long serialVersionUID = 1L;

    public StockInsuffisantException(ArticleStock article, int variation) {
        super(HttpStatus.CONFLICT, probleme(article, variation), null);
    }

    private static ProblemDetail probleme(ArticleStock article, int variation) {
        var probleme = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Variation " + variation + " impossible : " + article.getQuantitePhysique() + " en stock, dont "
                        + article.getQuantiteReservee() + " réservés pour des commandes.");
        probleme.setType(TypesProbleme.STOCK_INSUFFISANT);
        probleme.setTitle("Stock insuffisant");
        probleme.setProperty("quantitePhysique", article.getQuantitePhysique());
        probleme.setProperty("quantiteReservee", article.getQuantiteReservee());
        return probleme;
    }
}

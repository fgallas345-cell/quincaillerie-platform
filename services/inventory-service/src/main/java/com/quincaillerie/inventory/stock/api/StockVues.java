package com.quincaillerie.inventory.stock.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.quincaillerie.inventory.stock.ArticleStock;
import com.quincaillerie.inventory.stock.MouvementStock;
import com.quincaillerie.inventory.stock.ServiceStock;
import org.springframework.data.domain.Page;

/** Ce que l'API renvoie : jamais les entités JPA (le format JSON ne suit pas le schéma). */
public final class StockVues {

    private StockVues() {
    }

    /** Un article : les quantités, et s'il est sous son seuil (EF-14). */
    public record Article(UUID produitId, int quantitePhysique, int quantiteReservee, int quantiteDisponible,
                          int seuilAlerte, boolean sousLeSeuil, Instant modifieLe) {

        static Article de(ArticleStock article) {
            return new Article(article.getProduitId(), article.getQuantitePhysique(), article.getQuantiteReservee(),
                    article.disponible(), article.getSeuilAlerte(), article.sousLeSeuil(), article.getModifieLe());
        }
    }

    /** Un mouvement : qui, quand, combien, pourquoi (EF-10). */
    public record Mouvement(UUID id, MouvementStock.Type type, int variation, int physiqueApres, String motif,
                            String auteur, UUID commandeId, Instant survenuLe) {

        static Mouvement de(MouvementStock mouvement) {
            return new Mouvement(mouvement.getId(), mouvement.getType(), mouvement.getVariation(),
                    mouvement.getPhysiqueApres(), mouvement.getMotif(), mouvement.getAuteur(),
                    mouvement.getCommandeId(), mouvement.getSurvenuLe());
        }
    }

    /** Un article et ses derniers mouvements, les plus récents d'abord. */
    public record Detail(Article article, List<Mouvement> mouvements) {

        static Detail de(ServiceStock.Detail detail) {
            return new Detail(Article.de(detail.article()),
                    detail.mouvements().stream().map(Mouvement::de).toList());
        }
    }

    /** Une page, au même format que les listes d'order-service. */
    public record PageArticles(List<Article> contenu, int page, int taille, long totalElements, int totalPages) {

        static PageArticles de(Page<ArticleStock> page) {
            return new PageArticles(page.getContent().stream().map(Article::de).toList(), page.getNumber(),
                    page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }
}

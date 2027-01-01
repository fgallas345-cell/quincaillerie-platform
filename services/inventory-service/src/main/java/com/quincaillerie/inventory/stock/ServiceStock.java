package com.quincaillerie.inventory.stock;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Le stock vu par le gérant (EF-10, EF-14) : consulter, ajuster avec un motif, fixer un seuil
 * d'alerte.
 *
 * <p>Un ajustement est une VARIATION (+20, -3), pas une nouvelle valeur : deux gérants qui
 * ajustent en même temps voient leurs deux variations appliquées. Si une réservation modifie
 * l'article au même instant, le verrou optimiste le détecte et l'ajustement est rejoué sur le
 * stock relu, avec le même contrôle (jamais sous le réservé).
 */
@Service
public class ServiceStock {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceStock.class);
    static final int ESSAIS_MAX = 5;
    /** Nombre de mouvements renvoyés avec un article. */
    static final int HISTORIQUE = 20;

    /** Un article et ses derniers mouvements. */
    public record Detail(ArticleStock article, List<MouvementStock> mouvements) {
    }

    private final ArticleStockRepository articles;
    private final MouvementStockRepository mouvements;
    private final Clock horloge;
    private final TransactionTemplate transaction;
    private final TransactionTemplate lecture;

    public ServiceStock(ArticleStockRepository articles, MouvementStockRepository mouvements, Clock horloge,
                        PlatformTransactionManager gestionnaire) {
        this.articles = articles;
        this.mouvements = mouvements;
        this.horloge = horloge;
        this.transaction = new TransactionTemplate(gestionnaire);
        this.lecture = new TransactionTemplate(gestionnaire);
        this.lecture.setReadOnly(true);
    }

    /** Tous les articles, ou seulement ceux sous leur seuil (EF-14), par produit. */
    public Page<ArticleStock> lister(boolean sousLeSeuil, int page, int taille) {
        var demande = PageRequest.of(page, taille, Sort.by("produitId"));
        return lecture.execute(statut -> sousLeSeuil ? articles.findSousLeSeuil(demande) : articles.findAll(demande));
    }

    public Detail consulter(UUID produitId) {
        return lecture.execute(statut -> new Detail(trouver(produitId),
                mouvements.findByProduitIdOrderBySurvenuLeDesc(produitId, Limit.of(HISTORIQUE))));
    }

    /** EF-10 : ajuste le stock physique et trace le mouvement, dans la même transaction. */
    public Detail ajuster(UUID produitId, int variation, String motif, String auteur) {
        return avecNouvelsEssais(produitId, () -> {
            ArticleStock article = trouver(produitId);
            if (!article.peutAjuster(variation)) {
                throw new StockInsuffisantException(article, variation);
            }
            var maintenant = horloge.instant();
            article.ajuster(variation, maintenant);
            // saveAndFlush : l'UPDATE (et son contrôle de version) part ici, dans l'essai en cours.
            articles.saveAndFlush(article);
            mouvements.save(MouvementStock.ajustement(article, variation, motif.strip(), auteur, maintenant));
            LOG.atInfo().addKeyValue("produitId", produitId).addKeyValue("variation", variation)
                    .addKeyValue("physique", article.getQuantitePhysique()).addKeyValue("auteur", auteur)
                    .log("Stock ajusté");
            return new Detail(article, mouvements.findByProduitIdOrderBySurvenuLeDesc(produitId, Limit.of(HISTORIQUE)));
        });
    }

    /** EF-14 : le seuil sous lequel l'article apparaît dans les alertes. */
    public ArticleStock definirSeuil(UUID produitId, int seuil, String auteur) {
        return avecNouvelsEssais(produitId, () -> {
            ArticleStock article = trouver(produitId);
            article.definirSeuil(seuil, horloge.instant());
            articles.saveAndFlush(article);
            LOG.atInfo().addKeyValue("produitId", produitId).addKeyValue("seuil", seuil)
                    .addKeyValue("auteur", auteur).log("Seuil d'alerte modifié");
            return article;
        });
    }

    private ArticleStock trouver(UUID produitId) {
        return articles.findById(produitId).orElseThrow(() -> new ArticleIntrouvableException(produitId));
    }

    private <T> T avecNouvelsEssais(UUID produitId, Supplier<T> travail) {
        for (int essai = 1; ; essai++) {
            try {
                return transaction.execute(statut -> travail.get());
            } catch (ObjectOptimisticLockingFailureException e) {
                if (essai >= ESSAIS_MAX) {
                    throw e;
                }
                LOG.atInfo().addKeyValue("produitId", produitId).addKeyValue("essai", essai)
                        .log("Conflit sur le stock (verrou optimiste) : nouvel essai avec le stock relu");
            }
        }
    }
}

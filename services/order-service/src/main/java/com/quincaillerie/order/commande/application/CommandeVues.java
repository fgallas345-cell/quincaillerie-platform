package com.quincaillerie.order.commande.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.quincaillerie.order.commande.domaine.Commande;
import com.quincaillerie.order.commande.domaine.HistoriqueStatut;
import com.quincaillerie.order.commande.domaine.LigneCommande;
import com.quincaillerie.order.commande.domaine.StatutCommande;

/**
 * Ce que l'API renvoie. On n'expose jamais les entités JPA directement : le format JSON
 * resterait collé au schéma de la base, et des champs internes (clé d'idempotence,
 * empreinte, version) fuiteraient.
 */
public final class CommandeVues {

    private CommandeVues() {
    }

    /**
     * Une commande complète : lignes et historique daté (EF-07).
     *
     * @param payerAvant échéance du paiement (EF-09) tant que la commande attend son paiement ;
     *                   null sinon (l'interface affiche « à payer avant HH:MM »)
     */
    public record Detail(UUID id, StatutCommande statut, String telephone, long montantTotal,
                         List<LigneVue> lignes, List<EtapeVue> historique, Instant creeLe,
                         Instant payerAvant) {

        static Detail de(Commande commande) {
            return new Detail(commande.getId(), commande.getStatut(), commande.getTelephone(),
                    commande.getMontantTotal(),
                    commande.getLignes().stream().map(LigneVue::de).toList(),
                    commande.getHistorique().stream().map(EtapeVue::de).toList(),
                    commande.getCreeLe(),
                    commande.getStatut() == StatutCommande.STOCK_RESERVE ? commande.getExpireLe() : null);
        }
    }

    public record LigneVue(UUID produitId, String nomProduit, long prixUnitaire, int quantite, long sousTotal) {

        static LigneVue de(LigneCommande ligne) {
            return new LigneVue(ligne.getProduitId(), ligne.getNomProduit(), ligne.getPrixUnitaire(),
                    ligne.getQuantite(), ligne.sousTotal());
        }
    }

    public record EtapeVue(StatutCommande statut, String motif, Instant survenuLe) {

        static EtapeVue de(HistoriqueStatut etape) {
            return new EtapeVue(etape.getStatut(), etape.getMotif(), etape.getSurvenuLe());
        }
    }

    /** Une commande dans une liste : sans lignes ni historique, pour rester léger. */
    public record Resume(UUID id, StatutCommande statut, long montantTotal, int nombreArticles, Instant creeLe) {

        static Resume de(Commande commande) {
            return new Resume(commande.getId(), commande.getStatut(), commande.getMontantTotal(),
                    commande.nombreArticles(), commande.getCreeLe());
        }
    }

    /** Une page de résultats, avec de quoi construire la pagination côté interface. */
    public record Page<T>(List<T> contenu, int page, int taille, long totalElements, int totalPages) {
    }

    /** Résultat de la création : la commande, et si elle vient d'être créée ou rejouée. */
    public record Passage(Detail commande, boolean rejouee) {
    }
}

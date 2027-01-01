package com.quincaillerie.inventory.stock;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.quincaillerie.inventory.evenements.Outbox;
import com.quincaillerie.inventory.stock.Evenements.CommandeAnnulee;
import com.quincaillerie.inventory.stock.Evenements.CommandeConfirmee;
import com.quincaillerie.inventory.stock.Evenements.CommandeCreee;
import com.quincaillerie.inventory.stock.Evenements.StockRefuse;
import com.quincaillerie.inventory.stock.Evenements.StockReserve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Réserve le stock d'une commande, tout ou rien (EF-05), et répond par stock.reserve ou
 * stock.refuse. Puis, selon la suite de la saga, fait sortir ce stock du magasin (commande.confirmee)
 * ou le libère (commande.annulee).
 *
 * <p>Tout se passe dans UNE transaction : marquer l'événement traité (idempotence), réserver ou
 * refuser, écrire la réponse dans l'outbox. Soit tout est enregistré, soit rien.
 *
 * <p>Verrou optimiste : si une autre commande a modifié le même article pendant ce temps, la
 * transaction échoue au moment d'écrire. Elle est alors rejouée EN ENTIER, avec le stock relu :
 * la commande perdante constate qu'il ne reste plus rien et reçoit stock.refuse (R-09).
 */
@Service
public class ServiceReservation {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceReservation.class);
    /** Au-delà, l'échec remonte : le message sera relivré par RabbitMQ (puis file morte). */
    static final int ESSAIS_MAX = 5;

    private final ArticleStockRepository articles;
    private final ReservationRepository reservations;
    private final MouvementStockRepository mouvements;
    private final RegistreIdempotence registre;
    private final Outbox outbox;
    private final Clock horloge;
    private final TransactionTemplate transaction;

    public ServiceReservation(ArticleStockRepository articles, ReservationRepository reservations,
                              MouvementStockRepository mouvements, RegistreIdempotence registre, Outbox outbox,
                              Clock horloge, PlatformTransactionManager gestionnaire) {
        this.articles = articles;
        this.reservations = reservations;
        this.mouvements = mouvements;
        this.registre = registre;
        this.outbox = outbox;
        this.horloge = horloge;
        this.transaction = new TransactionTemplate(gestionnaire);
    }

    public void traiterCommandeCreee(UUID eventId, CommandeCreee commande) {
        avecNouvelsEssais(commande.commandeId(), () -> reserverOuRefuser(eventId, commande));
    }

    /** La commande est payée : le stock réservé sort du magasin (R-01 : une seule fois). */
    public void traiterCommandeConfirmee(UUID eventId, CommandeConfirmee commande) {
        avecNouvelsEssais(commande.commandeId(),
                () -> terminer(eventId, CommandeConfirmee.TYPE, commande.commandeId(), true));
    }

    /** La commande est annulée : le stock réservé redevient disponible (R-02). */
    public void traiterCommandeAnnulee(UUID eventId, CommandeAnnulee commande) {
        avecNouvelsEssais(commande.commandeId(), () -> {
            registre.retenirAnnulation(commande.commandeId(), commande.motif());
            terminer(eventId, CommandeAnnulee.TYPE, commande.commandeId(), false);
        });
    }

    /**
     * Exécute le traitement dans une transaction ; en cas de conflit de verrou optimiste (un autre
     * message a modifié le même article), tout est rejoué avec le stock relu.
     */
    private void avecNouvelsEssais(UUID commandeId, Runnable traitement) {
        for (int essai = 1; ; essai++) {
            try {
                transaction.executeWithoutResult(statut -> traitement.run());
                return;
            } catch (ObjectOptimisticLockingFailureException e) {
                if (essai >= ESSAIS_MAX) {
                    throw e;
                }
                LOG.atInfo().addKeyValue("commandeId", commandeId).addKeyValue("essai", essai)
                        .log("Conflit sur le stock (verrou optimiste) : nouvel essai avec le stock relu");
            }
        }
    }

    /** Confirme (sortie du stock) ou libère la réservation ACTIVE de la commande. */
    private void terminer(UUID eventId, String type, UUID commandeId, boolean confirmer) {
        if (!registre.marquerTraite(eventId, type)) {
            LOG.atInfo().addKeyValue("eventId", eventId).log("Événement déjà traité : ignoré (idempotence)");
            return;
        }
        var trouvee = reservations.findByCommandeId(commandeId);
        if (trouvee.isEmpty()) {
            // Rien n'a été réservé (stock refusé, ou commande.creee pas encore arrivé : dans ce
            // cas, l'annulation vient d'être retenue et la réservation n'aura jamais lieu).
            LOG.atInfo().addKeyValue("commandeId", commandeId).addKeyValue("type", type)
                    .log("Aucune réservation pour cette commande : rien à faire");
            return;
        }
        Reservation reservation = trouvee.get();
        if (reservation.getStatut() != Reservation.Statut.ACTIVE) {
            // Déjà confirmée ou libérée (même fait, autre eventId). Le retour en stock d'une
            // commande confirmée puis annulée (échec de livraison, EF-13) viendra avec les
            // mouvements de stock.
            LOG.atWarn().addKeyValue("commandeId", commandeId).addKeyValue("type", type)
                    .addKeyValue("statutReservation", reservation.getStatut())
                    .log("Réservation déjà terminée : événement ignoré");
            return;
        }

        Instant maintenant = horloge.instant();
        Map<UUID, ArticleStock> stock = articles.findAllById(reservation.getLignes().stream()
                        .map(Reservation.Ligne::produitId).toList()).stream()
                .collect(Collectors.toMap(ArticleStock::getProduitId, Function.identity()));
        for (Reservation.Ligne ligne : reservation.getLignes()) {
            ArticleStock article = stock.get(ligne.produitId());
            if (article == null) {
                throw new IllegalStateException("Article réservé introuvable : " + ligne.produitId());
            }
            if (confirmer) {
                article.sortir(ligne.quantite(), maintenant);
                // Le stock physique baisse : le mouvement est tracé (EF-10), comme un ajustement.
                mouvements.save(MouvementStock.vente(article, ligne.quantite(), commandeId, maintenant));
            } else {
                article.liberer(ligne.quantite(), maintenant);
            }
        }
        if (confirmer) {
            reservation.confirmer(maintenant);
        } else {
            reservation.liberer(maintenant);
        }
        LOG.atInfo().addKeyValue("commandeId", commandeId).addKeyValue("reservationId", reservation.getId())
                .log(confirmer ? "Commande confirmée : stock sorti" : "Commande annulée : stock libéré");
    }

    private void reserverOuRefuser(UUID eventId, CommandeCreee commande) {
        if (!registre.marquerTraite(eventId, CommandeCreee.TYPE)) {
            LOG.atInfo().addKeyValue("eventId", eventId).log("Événement déjà traité : ignoré (idempotence)");
            return;
        }
        if (registre.estAnnulee(commande.commandeId())) {
            // L'annulation est arrivée AVANT la commande (ordre non garanti, ADR-0008) : on ne
            // réserve rien, et on ne répond rien (order-service a déjà annulé la commande).
            // Si les deux messages sont traités exactement en même temps, aucun ne voit l'autre et la
            // réservation peut se faire : order-service reçoit alors stock.reserve sur une commande
            // ANNULEE et redemande la libération (ADR-0008). Le stock n'est jamais bloqué.
            LOG.atInfo().addKeyValue("commandeId", commande.commandeId())
                    .log("Commande déjà annulée avant son arrivée : rien n'est réservé");
            return;
        }
        if (reservations.findByCommandeId(commande.commandeId()).isPresent()) {
            // Même commande, autre eventId : ne devrait pas arriver, mais ne réserve jamais deux fois.
            LOG.atWarn().addKeyValue("commandeId", commande.commandeId())
                    .log("Commande déjà réservée : nouvelle demande ignorée");
            return;
        }

        Map<UUID, Integer> demandes = quantitesParProduit(commande);
        Map<UUID, ArticleStock> stock = articles.findAllById(demandes.keySet()).stream()
                .collect(Collectors.toMap(ArticleStock::getProduitId, Function.identity()));

        List<StockRefuse.ProduitManquant> manquants = demandes.entrySet().stream()
                .filter(demande -> {
                    ArticleStock article = stock.get(demande.getKey());
                    return article == null || !article.peutReserver(demande.getValue());
                })
                .map(demande -> new StockRefuse.ProduitManquant(demande.getKey(), demande.getValue(),
                        stock.containsKey(demande.getKey()) ? stock.get(demande.getKey()).disponible() : 0))
                .toList();

        if (!manquants.isEmpty()) {
            // Tout ou rien : un seul produit manquant, et rien n'est réservé.
            outbox.enregistrer(StockRefuse.TYPE, new StockRefuse(commande.commandeId(), manquants));
            LOG.atInfo().addKeyValue("commandeId", commande.commandeId())
                    .addKeyValue("produitsManquants", manquants.size()).log("Stock insuffisant : commande refusée");
            return;
        }

        Instant maintenant = horloge.instant();
        demandes.forEach((produitId, quantite) -> stock.get(produitId).reserver(quantite, maintenant));
        Reservation reservation = reservations.save(new Reservation(commande.commandeId(),
                demandes.entrySet().stream().map(d -> new Reservation.Ligne(d.getKey(), d.getValue())).toList(),
                maintenant));
        outbox.enregistrer(StockReserve.TYPE, new StockReserve(commande.commandeId(), reservation.getId()));
        LOG.atInfo().addKeyValue("commandeId", commande.commandeId())
                .addKeyValue("reservationId", reservation.getId()).log("Stock réservé");
    }

    /**
     * Quantités par produit, dans l'ordre de la commande. Si un produit apparaît deux fois
     * (order-service l'interdit, mais le contrat ne l'exclut pas), les quantités s'additionnent.
     */
    private static Map<UUID, Integer> quantitesParProduit(CommandeCreee commande) {
        return commande.lignes().stream().collect(Collectors.toMap(
                CommandeCreee.Ligne::produitId, CommandeCreee.Ligne::quantite, Integer::sum, LinkedHashMap::new));
    }
}

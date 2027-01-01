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
 * stock.refuse.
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
    private final RegistreIdempotence registre;
    private final Outbox outbox;
    private final Clock horloge;
    private final TransactionTemplate transaction;

    public ServiceReservation(ArticleStockRepository articles, ReservationRepository reservations,
                              RegistreIdempotence registre, Outbox outbox, Clock horloge,
                              PlatformTransactionManager gestionnaire) {
        this.articles = articles;
        this.reservations = reservations;
        this.registre = registre;
        this.outbox = outbox;
        this.horloge = horloge;
        this.transaction = new TransactionTemplate(gestionnaire);
    }

    public void traiterCommandeCreee(UUID eventId, CommandeCreee commande) {
        for (int essai = 1; ; essai++) {
            try {
                transaction.executeWithoutResult(statut -> reserverOuRefuser(eventId, commande));
                return;
            } catch (ObjectOptimisticLockingFailureException e) {
                if (essai >= ESSAIS_MAX) {
                    throw e;
                }
                LOG.atInfo().addKeyValue("commandeId", commande.commandeId()).addKeyValue("essai", essai)
                        .log("Conflit sur le stock (verrou optimiste) : nouvel essai avec le stock relu");
            }
        }
    }

    private void reserverOuRefuser(UUID eventId, CommandeCreee commande) {
        if (!registre.marquerTraite(eventId, CommandeCreee.TYPE)) {
            LOG.atInfo().addKeyValue("eventId", eventId).log("Événement déjà traité : ignoré (idempotence)");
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

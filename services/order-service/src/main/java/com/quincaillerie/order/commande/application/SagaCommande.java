package com.quincaillerie.order.commande.application;

import java.time.Clock;
import java.util.UUID;
import java.util.function.Consumer;

import com.quincaillerie.order.commande.domaine.Commande;
import com.quincaillerie.order.commande.domaine.CommandeRepository;
import com.quincaillerie.order.commande.domaine.StatutCommande;
import com.quincaillerie.order.evenements.EvenementsSaga.CommandeAnnulee;
import com.quincaillerie.order.evenements.EvenementsSaga.CommandeConfirmee;
import com.quincaillerie.order.evenements.EvenementsSaga.PaiementDemande;
import com.quincaillerie.order.evenements.EvenementsSaga.PaiementEchoue;
import com.quincaillerie.order.evenements.EvenementsSaga.PaiementReussi;
import com.quincaillerie.order.evenements.EvenementsSaga.RemboursementDemande;
import com.quincaillerie.order.evenements.EvenementsSaga.StockRefuse;
import com.quincaillerie.order.evenements.EvenementsSaga.StockReserve;
import com.quincaillerie.order.evenements.Outbox;
import com.quincaillerie.order.evenements.RegistreIdempotence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Le chef d'orchestre de la saga (ADR-0008) : à chaque réponse d'un autre service, il fait
 * avancer la commande et publie la demande suivante, ou l'action inverse.
 *
 * <pre>
 * stock.reserve    EN_ATTENTE    → STOCK_RESERVE  publie paiement.demande
 * stock.refuse     EN_ATTENTE    → ANNULEE        (rien n'est réservé : rien à libérer)
 * paiement.reussi  STOCK_RESERVE → CONFIRMEE      publie commande.confirmee
 * paiement.echoue  STOCK_RESERVE → ANNULEE        publie commande.annulee (libère le stock)
 * paiement.reussi  ANNULEE       reste ANNULEE    publie remboursement.demande (R-04)
 * </pre>
 *
 * <p>Chaque message est traité dans UNE transaction : idempotence, changement de statut, message
 * suivant dans l'outbox. Un message qui arrive dans un statut où il n'a plus de sens (doublon
 * avec un autre eventId, réponse tardive) est ignoré et journalisé : jamais de transition hors du
 * cycle de vie.
 */
@Service
public class SagaCommande {

    private static final Logger LOG = LoggerFactory.getLogger(SagaCommande.class);
    /** Au-delà, l'échec remonte : le message sera relivré par RabbitMQ (puis file morte). */
    static final int ESSAIS_MAX = 5;
    static final String MOTIF_STOCK = "Stock insuffisant";

    private final CommandeRepository commandes;
    private final RegistreIdempotence registre;
    private final Outbox outbox;
    private final Clock horloge;
    private final TransactionTemplate transaction;

    public SagaCommande(CommandeRepository commandes, RegistreIdempotence registre, Outbox outbox, Clock horloge,
                        PlatformTransactionManager gestionnaire) {
        this.commandes = commandes;
        this.registre = registre;
        this.outbox = outbox;
        this.horloge = horloge;
        this.transaction = new TransactionTemplate(gestionnaire);
    }

    public void stockReserve(UUID eventId, StockReserve evenement) {
        traiter(eventId, StockReserve.TYPE, evenement.commandeId(), commande -> {
            switch (commande.getStatut()) {
                case EN_ATTENTE -> {
                    commande.marquerStockReserve(evenement.reservationId(), horloge.instant());
                    outbox.enregistrer(PaiementDemande.TYPE, new PaiementDemande(commande.getId(),
                            commande.getMontantTotal(), commande.getTelephone()));
                    journal(commande, "Stock réservé : paiement demandé");
                }
                // Annulée entre-temps (délai dépassé, annulation : lot 4.5) : le stock vient
                // d'être réservé pour rien, on demande à inventory-service de le libérer.
                case ANNULEE -> {
                    outbox.enregistrer(CommandeAnnulee.TYPE, new CommandeAnnulee(commande.getId(),
                            "Commande déjà annulée : réservation tardive libérée"));
                    journal(commande, "Réservation arrivée après l'annulation : libération demandée");
                }
                default -> ignore(commande, StockReserve.TYPE);
            }
        });
    }

    public void stockRefuse(UUID eventId, StockRefuse evenement) {
        traiter(eventId, StockRefuse.TYPE, evenement.commandeId(), commande -> {
            if (commande.getStatut() == StatutCommande.EN_ATTENTE) {
                commande.annuler(MOTIF_STOCK, horloge.instant());
                journal(commande, "Stock insuffisant : commande annulée");
            } else {
                ignore(commande, StockRefuse.TYPE);
            }
        });
    }

    public void paiementReussi(UUID eventId, PaiementReussi evenement) {
        traiter(eventId, PaiementReussi.TYPE, evenement.commandeId(), commande -> {
            switch (commande.getStatut()) {
                case STOCK_RESERVE -> {
                    commande.confirmerPaiement(evenement.paiementId(), horloge.instant());
                    outbox.enregistrer(CommandeConfirmee.TYPE, new CommandeConfirmee(commande.getId()));
                    journal(commande, "Paiement reçu : commande confirmée");
                }
                // R-04 : l'argent du client est rendu, la commande reste annulée.
                case ANNULEE -> rembourser(commande, evenement.paiementId(), "Paiement reçu après l'annulation");
                // Le paiement n'est demandé qu'après stock.reserve : il ne peut pas arriver avant.
                case EN_ATTENTE -> throw new IllegalArgumentException(
                        "paiement.reussi pour une commande EN_ATTENTE : " + commande.getId());
                default -> {
                    if (evenement.paiementId().equals(commande.getPaiementId())) {
                        ignore(commande, PaiementReussi.TYPE);
                    } else {
                        // Payée deux fois (deux paiements différents) : le second est rendu.
                        rembourser(commande, evenement.paiementId(), "Second paiement pour une commande déjà payée");
                    }
                }
            }
        });
    }

    public void paiementEchoue(UUID eventId, PaiementEchoue evenement) {
        traiter(eventId, PaiementEchoue.TYPE, evenement.commandeId(), commande -> {
            if (commande.getStatut() == StatutCommande.STOCK_RESERVE) {
                String motif = Commande.motifBorne("Paiement refusé : " + evenement.motif());
                commande.annuler(motif, horloge.instant());
                outbox.enregistrer(CommandeAnnulee.TYPE, new CommandeAnnulee(commande.getId(), motif));
                journal(commande, "Paiement refusé : commande annulée, libération du stock demandée");
            } else {
                ignore(commande, PaiementEchoue.TYPE);
            }
        });
    }

    /**
     * Idempotence, lecture de la commande, action : dans une transaction. En cas de conflit de
     * verrou optimiste (une autre transaction a modifié la même commande), tout est rejoué avec
     * la commande relue.
     */
    private void traiter(UUID eventId, String type, UUID commandeId, Consumer<Commande> action) {
        for (int essai = 1; ; essai++) {
            try {
                transaction.executeWithoutResult(statut -> {
                    if (!registre.marquerTraite(eventId, type)) {
                        LOG.atInfo().addKeyValue("eventId", eventId).addKeyValue("type", type)
                                .log("Événement déjà traité : ignoré (idempotence)");
                        return;
                    }
                    Commande commande = commandes.findById(commandeId)
                            .orElseThrow(() -> new IllegalArgumentException("Commande inconnue : " + commandeId));
                    action.accept(commande);
                });
                return;
            } catch (ObjectOptimisticLockingFailureException e) {
                if (essai >= ESSAIS_MAX) {
                    throw e;
                }
                LOG.atInfo().addKeyValue("commandeId", commandeId).addKeyValue("essai", essai)
                        .log("Conflit sur la commande (verrou optimiste) : nouvel essai");
            }
        }
    }

    private void rembourser(Commande commande, UUID paiementId, String raison) {
        outbox.enregistrer(RemboursementDemande.TYPE, new RemboursementDemande(commande.getId(), paiementId));
        LOG.atWarn().addKeyValue("commandeId", commande.getId()).addKeyValue("paiementId", paiementId)
                .addKeyValue("statut", commande.getStatut()).log(raison + " : remboursement demandé");
    }

    private static void journal(Commande commande, String message) {
        LOG.atInfo().addKeyValue("commandeId", commande.getId()).addKeyValue("statut", commande.getStatut())
                .log(message);
    }

    private static void ignore(Commande commande, String type) {
        LOG.atWarn().addKeyValue("commandeId", commande.getId()).addKeyValue("statut", commande.getStatut())
                .addKeyValue("type", type).log("Événement sans effet dans ce statut : ignoré");
    }
}

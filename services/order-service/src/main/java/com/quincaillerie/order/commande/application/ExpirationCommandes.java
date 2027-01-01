package com.quincaillerie.order.commande.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.quincaillerie.order.commande.domaine.CommandeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * EF-09, R-03 : chaque minute, annule les commandes dont le paiement n'est pas arrivé dans les
 * 15 minutes, et demande la libération de leur stock.
 *
 * <p>Chaque commande est traitée dans sa propre transaction : une erreur sur l'une n'empêche
 * pas les autres. Plusieurs instances d'order-service peuvent lancer cette tâche en même temps :
 * le verrou optimiste garantit qu'une commande n'est annulée qu'une fois, et une commande payée
 * à la dernière seconde n'est pas annulée (la saga relit son statut).
 */
@Component
public class ExpirationCommandes {

    private static final Logger LOG = LoggerFactory.getLogger(ExpirationCommandes.class);
    private static final int TAILLE_LOT = 100;

    private final CommandeRepository commandes;
    private final SagaCommande saga;
    private final Clock horloge;

    public ExpirationCommandes(CommandeRepository commandes, SagaCommande saga, Clock horloge) {
        this.commandes = commandes;
        this.saga = saga;
        this.horloge = horloge;
    }

    /** @return le nombre de commandes annulées (public pour les tests) */
    @Scheduled(fixedDelayString = "${commande.intervalle-expiration:1m}")
    public int annulerLesCommandesImpayees() {
        List<UUID> expirees = commandes.findIdsPaiementExpire(horloge.instant(), Limit.of(TAILLE_LOT));
        int annulees = 0;
        for (UUID id : expirees) {
            try {
                if (saga.expirer(id)) {
                    annulees++;
                }
            } catch (RuntimeException e) {
                // La commande sera retentée à la prochaine minute.
                LOG.atError().addKeyValue("commandeId", id).log("Expiration impossible pour l'instant", e);
            }
        }
        return annulees;
    }
}

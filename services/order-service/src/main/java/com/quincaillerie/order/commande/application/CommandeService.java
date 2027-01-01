package com.quincaillerie.order.commande.application;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.quincaillerie.order.catalogue.Catalogue;
import com.quincaillerie.order.catalogue.ProduitCatalogue;
import com.quincaillerie.order.commande.domaine.Commande;
import com.quincaillerie.order.commande.domaine.CommandeRepository;
import com.quincaillerie.order.commande.domaine.LigneACreer;
import com.quincaillerie.order.evenements.CommandeCreee;
import com.quincaillerie.order.evenements.Outbox;
import com.quincaillerie.order.web.FiltreCorrelationId;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cas d'usage des commandes : passer, consulter, lister.
 *
 * <p>Les transactions sont écrites explicitement ({@link TransactionTemplate}) pour la
 * création : en cas de double requête simultanée, il faut rattraper l'erreur de la base
 * APRÈS l'échec de la première transaction, puis relire dans une seconde transaction.
 */
@Service
public class CommandeService {

    private static final Logger LOG = LoggerFactory.getLogger(CommandeService.class);
    private static final String CONTRAINTE_IDEMPOTENCE = "uk_commande_client_idempotency";

    private final CommandeRepository commandes;
    private final Catalogue catalogue;
    private final Clock horloge;
    private final Outbox outbox;
    private final TransactionTemplate transaction;
    private final TransactionTemplate lecture;

    public CommandeService(CommandeRepository commandes, Catalogue catalogue, Clock horloge, Outbox outbox,
                           PlatformTransactionManager gestionnaire) {
        this.commandes = commandes;
        this.catalogue = catalogue;
        this.horloge = horloge;
        this.outbox = outbox;
        this.transaction = new TransactionTemplate(gestionnaire);
        this.lecture = new TransactionTemplate(gestionnaire);
        this.lecture.setReadOnly(true);
    }

    /**
     * Crée une commande EN_ATTENTE, ou renvoie celle déjà créée avec la même
     * Idempotency-Key (un double clic ne crée qu'une commande).
     */
    public CommandeVues.Passage passer(PasserCommande demande) {
        String empreinte = EmpreinteRequete.calculer(demande);

        // 1. Lecture courte : cette commande existe-t-elle déjà (double clic) ?
        Optional<CommandeVues.Passage> dejaPassee = lecture.execute(statut ->
                commandes.findByClientIdAndIdempotencyKey(demande.clientId(), demande.idempotencyKey())
                        .map(commande -> rejouee(commande, empreinte)));
        if (dejaPassee != null && dejaPassee.isPresent()) {
            return dejaPassee.get();
        }

        // 2. Appel au catalogue HORS de toute transaction : aucune connexion à la base n'est
        //    gardée ouverte pendant l'attente réseau (jusqu'à 2 s). Sinon, quelques commandes
        //    simultanées face à un catalogue lent épuiseraient le pool de connexions, et plus
        //    aucune requête ne passerait, même une simple lecture de commande.
        //    Catalogue indisponible : exception 503 ici, AVANT toute écriture (R-08).
        List<LigneACreer> lignes = lignesAuPrixDuCatalogue(demande);

        // 3. Écriture courte.
        try {
            return transaction.execute(statut -> creer(demande, empreinte, lignes));
        } catch (DataIntegrityViolationException e) {
            if (!violeContrainte(e, CONTRAINTE_IDEMPOTENCE)) {
                throw e;
            }
            // Deux requêtes identiques sont arrivées en même temps : l'autre a gagné
            // l'INSERT. On relit sa commande dans une nouvelle transaction.
            LOG.info("Requête simultanée avec la même Idempotency-Key : commande existante renvoyée");
            return lecture.execute(statut -> rejouer(demande, empreinte));
        }
    }

    /** Lit nom et prix dans le catalogue (EF-04) et refuse les produits inconnus ou désactivés. */
    private List<LigneACreer> lignesAuPrixDuCatalogue(PasserCommande demande) {
        var produits = catalogue.trouverProduits(demande.lignes().stream().map(PasserCommande.Ligne::produitId).toList());
        verifierCommandables(demande, produits);
        return demande.lignes().stream()
                .map(ligne -> {
                    ProduitCatalogue produit = produits.get(ligne.produitId());
                    return new LigneACreer(produit.id(), produit.nom(), produit.prix(), ligne.quantite());
                })
                .toList();
    }

    private CommandeVues.Passage creer(PasserCommande demande, String empreinte, List<LigneACreer> lignes) {
        Commande commande = Commande.creer(demande.clientId(), demande.telephone(), demande.idempotencyKey(),
                empreinte, lignes, MDC.get(FiltreCorrelationId.CLE_MDC), horloge.instant());
        // saveAndFlush : envoie l'INSERT tout de suite, pour qu'une violation de contrainte
        // soit levée ici, dans ce try, et pas plus tard au commit.
        commandes.saveAndFlush(commande);
        // Dans la MÊME transaction que la commande (ADR-0008) : la commande et son événement
        // sont enregistrés ensemble, ou pas du tout. RabbitMQ n'est pas appelé ici : le relais
        // de l'outbox publiera l'événement, même si RabbitMQ est arrêté en ce moment (R-06).
        outbox.enregistrer(CommandeCreee.TYPE, new CommandeCreee(commande.getId(),
                commande.getLignes().stream()
                        .map(ligne -> new CommandeCreee.Ligne(ligne.getProduitId(), ligne.getQuantite()))
                        .toList()));
        // Log structuré : chaque valeur devient un champ JSON qu'on peut filtrer dans Grafana.
        // Jamais le téléphone : aucune donnée personnelle complète dans les logs.
        LOG.atInfo()
                .addKeyValue("commandeId", commande.getId())
                .addKeyValue("montantTotal", commande.getMontantTotal())
                .addKeyValue("nombreLignes", lignes.size())
                .log("Commande créée");
        return new CommandeVues.Passage(CommandeVues.Detail.de(commande), false);
    }

    private CommandeVues.Passage rejouer(PasserCommande demande, String empreinte) {
        var commande = commandes.findByClientIdAndIdempotencyKey(demande.clientId(), demande.idempotencyKey())
                .orElseThrow(() -> new IllegalStateException("Commande attendue après violation d'unicité"));
        return rejouee(commande, empreinte);
    }

    private static CommandeVues.Passage rejouee(Commande commande, String empreinte) {
        if (!commande.getEmpreinteRequete().equals(empreinte)) {
            LOG.atWarn().addKeyValue("commandeId", commande.getId())
                    .log("Idempotency-Key réutilisée pour une requête différente");
            throw new CleIdempotenceReutiliseeException();
        }
        LOG.atInfo().addKeyValue("commandeId", commande.getId()).log("Commande rejouée (même Idempotency-Key)");
        return new CommandeVues.Passage(CommandeVues.Detail.de(commande), true);
    }

    private static void verifierCommandables(PasserCommande demande, Map<UUID, ProduitCatalogue> produits) {
        List<UUID> inconnus = demande.lignes().stream()
                .map(PasserCommande.Ligne::produitId)
                .filter(id -> !produits.containsKey(id))
                .toList();
        List<UUID> desactives = produits.values().stream()
                .filter(produit -> !produit.actif())
                .map(ProduitCatalogue::id)
                .toList();
        if (!inconnus.isEmpty() || !desactives.isEmpty()) {
            throw new ProduitsIndisponiblesException(inconnus, desactives);
        }
    }

    /** Une commande du client, avec lignes et historique ; 404 si elle est à un autre. */
    public CommandeVues.Detail consulter(String clientId, UUID id) {
        return lecture.execute(statut -> commandes.findWithLignesById(id)
                .filter(commande -> commande.appartientA(clientId))
                .map(CommandeVues.Detail::de)
                .orElseThrow(() -> new CommandeIntrouvableException(id)));
    }

    /** Les commandes du client, les plus récentes d'abord. */
    public CommandeVues.Page<CommandeVues.Resume> lister(String clientId, int page, int taille) {
        return lecture.execute(statut -> {
            var resultat = commandes.findByClientId(clientId,
                    PageRequest.of(page, taille, Sort.by(Sort.Direction.DESC, "creeLe")));
            return new CommandeVues.Page<>(
                    resultat.getContent().stream().map(CommandeVues.Resume::de).toList(),
                    resultat.getNumber(), resultat.getSize(), resultat.getTotalElements(), resultat.getTotalPages());
        });
    }

    private static boolean violeContrainte(Throwable erreur, String contrainte) {
        for (Throwable cause = erreur; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && contrainte.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}

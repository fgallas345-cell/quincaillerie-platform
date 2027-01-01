import { randomUUID } from 'node:crypto';
import { Injectable, Logger } from '@nestjs/common';
import { DataSource, QueryFailedError, type EntityManager } from 'typeorm';
import { EvenementInvalide } from '../messagerie/enveloppe.js';
import { Outbox } from '../messagerie/outbox.js';
import { RegistreIdempotence } from '../messagerie/registre-idempotence.js';
import { Paiement } from './paiement.entity.js';
import { Remboursement } from './remboursement.entity.js';
import { masquerTelephone, simulerOperateur } from './simulation.js';

/** Reçu d'order-service (contrat paiement.demande v1). */
export interface PaiementDemande {
  commandeId: string;
  montant: number;
  telephone: string;
}

/** Reçu d'order-service (contrat remboursement.demande v1). */
export interface RemboursementDemande {
  commandeId: string;
  paiementId: string;
}

export const MOTIF_REMBOURSEMENT = 'Remboursement demandé par order-service';
/** Conflit d'unicité (deux messages simultanés pour la même commande) : on rejoue. */
const VIOLATION_UNICITE = '23505';
const ESSAIS_MAX = 3;

/**
 * Le paiement simulé et le remboursement (EF-06, R-04).
 *
 * Chaque message est traité dans UNE transaction : idempotence, écriture du paiement, réponse
 * dans l'outbox. Soit tout est enregistré, soit rien (et le message sera retraité).
 */
@Injectable()
export class PaiementsService {
  private readonly journal = new Logger(PaiementsService.name);

  constructor(
    private readonly base: DataSource,
    private readonly registre: RegistreIdempotence,
    private readonly outbox: Outbox,
  ) {}

  async traiterPaiementDemande(
    eventId: string,
    demande: PaiementDemande,
    correlationId: string,
  ): Promise<void> {
    await this.avecNouvelsEssais(async (manager) => {
      if (
        !(await this.registre.marquerTraite(
          manager,
          eventId,
          'paiement.demande',
        ))
      ) {
        this.journal.log(
          `Événement ${eventId} déjà traité : ignoré (idempotence)`,
        );
        return;
      }
      const existant = await manager.findOneBy(Paiement, {
        commandeId: demande.commandeId,
      });
      if (existant !== null) {
        // Même commande, autre eventId : on ne paie jamais deux fois.
        this.journal.warn(
          `Commande ${demande.commandeId} déjà payée (paiement ${existant.id}, ${existant.statut}) : demande ignorée`,
        );
        return;
      }

      const resultat = simulerOperateur(demande.telephone);
      const maintenant = new Date();
      const paiement: Paiement = {
        id: randomUUID(),
        commandeId: demande.commandeId,
        montant: demande.montant,
        telephoneMasque: masquerTelephone(demande.telephone),
        statut:
          resultat.issue === 'SANS_REPONSE' ? 'EN_ATTENTE' : resultat.issue,
        motif: resultat.issue === 'ECHOUE' ? resultat.motif : null,
        creeLe: maintenant,
        modifieLe: maintenant,
      };
      await manager.insert(Paiement, paiement);

      switch (resultat.issue) {
        case 'REUSSI':
          await this.outbox.enregistrer(
            manager,
            'paiement.reussi',
            { commandeId: paiement.commandeId, paiementId: paiement.id },
            correlationId,
          );
          break;
        case 'ECHOUE':
          await this.outbox.enregistrer(
            manager,
            'paiement.echoue',
            { commandeId: paiement.commandeId, motif: resultat.motif },
            correlationId,
          );
          break;
        case 'SANS_REPONSE':
          // Aucune réponse : order-service annulera la commande après 15 min (R-03, étape 4.5).
          break;
      }
      // Jamais le téléphone complet : seulement sa version masquée.
      this.journal.log(
        `Paiement ${paiement.id} de ${paiement.montant} FCFA (${paiement.telephoneMasque}) : ${resultat.issue}`,
      );
    });
  }

  async traiterRemboursementDemande(
    eventId: string,
    demande: RemboursementDemande,
  ): Promise<void> {
    await this.avecNouvelsEssais(async (manager) => {
      if (
        !(await this.registre.marquerTraite(
          manager,
          eventId,
          'remboursement.demande',
        ))
      ) {
        this.journal.log(
          `Événement ${eventId} déjà traité : ignoré (idempotence)`,
        );
        return;
      }
      // FOR UPDATE : deux remboursements simultanés du même paiement s'attendent.
      const paiement = await manager.findOne(Paiement, {
        where: { id: demande.paiementId },
        lock: { mode: 'pessimistic_write' },
      });
      if (paiement === null || paiement.commandeId !== demande.commandeId) {
        // Un paiement qu'on n'a jamais fait, ou pas pour cette commande : un humain doit voir.
        throw new EvenementInvalide(
          `Paiement ${demande.paiementId} inconnu pour la commande ${demande.commandeId}`,
        );
      }
      if (paiement.statut !== 'REUSSI') {
        this.journal.warn(
          `Paiement ${paiement.id} ${paiement.statut} : rien à rembourser, demande ignorée`,
        );
        return;
      }
      const maintenant = new Date();
      await manager.insert(Remboursement, {
        id: randomUUID(),
        paiementId: paiement.id,
        montant: paiement.montant,
        motif: MOTIF_REMBOURSEMENT,
        creeLe: maintenant,
      });
      await manager.update(Paiement, paiement.id, {
        statut: 'REMBOURSE',
        modifieLe: maintenant,
      });
      this.journal.log(
        `Remboursement simulé de ${paiement.montant} FCFA pour le paiement ${paiement.id} (commande ${paiement.commandeId})`,
      );
    });
  }

  /** Les paiements d'une commande, les plus récents d'abord, avec leur remboursement. */
  async lister(
    commandeId: string,
  ): Promise<{ paiement: Paiement; remboursement: Remboursement | null }[]> {
    const paiements = await this.base.getRepository(Paiement).find({
      where: { commandeId },
      order: { creeLe: 'DESC' },
    });
    // Attention : pour TypeORM, « where: [] » veut dire « aucun filtre », donc TOUTES les
    // lignes. Sans paiement, on s'arrête ici.
    if (paiements.length === 0) {
      return [];
    }
    const remboursements = await this.base.getRepository(Remboursement).find({
      where: paiements.map((p) => ({ paiementId: p.id })),
    });
    return paiements.map((paiement) => ({
      paiement,
      remboursement:
        remboursements.find((r) => r.paiementId === paiement.id) ?? null,
    }));
  }

  /**
   * Transaction complète ; si deux messages simultanés pour la même commande se heurtent à une
   * contrainte d'unicité, tout est rejoué : le second voit alors le travail du premier.
   */
  private async avecNouvelsEssais(
    traitement: (manager: EntityManager) => Promise<void>,
  ): Promise<void> {
    for (let essai = 1; ; essai++) {
      try {
        await this.base.transaction(traitement);
        return;
      } catch (erreur) {
        const conflit =
          erreur instanceof QueryFailedError &&
          (erreur.driverError as { code?: string }).code === VIOLATION_UNICITE;
        if (!conflit || essai >= ESSAIS_MAX) {
          throw erreur;
        }
        this.journal.log(`Conflit d'unicité : nouvel essai (${essai})`);
      }
    }
  }
}

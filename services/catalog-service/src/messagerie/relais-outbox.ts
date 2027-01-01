import {
  Inject,
  Injectable,
  Logger,
  OnApplicationBootstrap,
  OnApplicationShutdown,
} from '@nestjs/common';
import { DataSource, IsNull } from 'typeorm';
import { ConnexionRabbitmq, type Publieur } from './connexion-rabbitmq.js';
import { MessageSortant } from './message-sortant.entity.js';

const TAILLE_LOT = 100;

/**
 * Publie les événements en attente dans l'outbox vers RabbitMQ (ADR-0008), comme
 * RelaisOutbox dans les services Spring Boot :
 * - toutes les 500 ms (OUTBOX_INTERVALLE_MS), un lot de 100 messages au plus, dans l'ordre ;
 * - un message n'est marqué publié qu'après l'accusé de réception de RabbitMQ ;
 * - au premier échec, on s'arrête pour ce tour : un événement ne double jamais un autre resté
 *   bloqué ; l'échec est noté sur la ligne (tentatives, derniere_erreur) ;
 * - aucune transaction ouverte pendant l'envoi réseau. Si le service tombe entre l'envoi et le
 *   marquage, le message repartira : doublon assumé, absorbé par l'idempotence.
 */
@Injectable()
export class RelaisOutbox
  implements OnApplicationBootstrap, OnApplicationShutdown
{
  private readonly journal = new Logger(RelaisOutbox.name);
  private readonly intervalleMs = Number(
    process.env.OUTBOX_INTERVALLE_MS ?? 500,
  );
  private minuteur?: NodeJS.Timeout;
  private enCours?: Promise<void>;
  private arret = false;
  /** Un seul avertissement par panne, pas un toutes les 500 ms. */
  private enPanne = false;
  /** Idem pour la base : une base arrêtée ne doit pas produire deux logs par seconde. */
  private baseEnPanne = false;

  constructor(
    private readonly base: DataSource,
    @Inject(ConnexionRabbitmq) private readonly publieur: Publieur,
  ) {}

  onApplicationBootstrap(): void {
    this.programmer();
  }

  async onApplicationShutdown(): Promise<void> {
    this.arret = true;
    clearTimeout(this.minuteur);
    // Laisse le tour en cours finir, pour ne pas couper un marquage « publié ».
    await this.enCours;
  }

  /** Un tour du relais. Public pour les tests. */
  async publierEnAttente(): Promise<number> {
    const lot = await this.base.getRepository(MessageSortant).find({
      where: { publieLe: IsNull() },
      order: { numero: 'ASC' },
      take: TAILLE_LOT,
    });
    let publies = 0;
    for (const message of lot) {
      const correlationId = message.contenu.correlationId;
      try {
        await this.publieur.publier(
          message.type,
          Buffer.from(JSON.stringify(message.contenu), 'utf8'),
          { messageId: message.id, correlationId },
        );
      } catch (erreur) {
        const cause = erreur instanceof Error ? erreur.message : String(erreur);
        await this.base.getRepository(MessageSortant).update(message.id, {
          tentatives: () => 'tentatives + 1',
          derniereErreur: cause.slice(0, 500),
        });
        if (!this.enPanne) {
          this.enPanne = true;
          this.journal.warn(
            `RabbitMQ injoignable : les événements attendent dans l'outbox (${cause})`,
          );
        }
        return publies;
      }
      await this.base
        .getRepository(MessageSortant)
        .update(message.id, { publieLe: new Date() });
      publies++;
    }
    if (publies > 0 && this.enPanne) {
      this.enPanne = false;
      this.journal.log(
        `RabbitMQ de nouveau joignable : envoi repris (${publies} publiés)`,
      );
    }
    return publies;
  }

  /** Délai fixe APRÈS chaque tour : deux tours ne se chevauchent jamais. */
  private programmer(): void {
    if (this.arret) {
      return;
    }
    this.minuteur = setTimeout(() => {
      this.enCours = this.publierEnAttente()
        .then(() => {
          if (this.baseEnPanne) {
            this.baseEnPanne = false;
            this.journal.log(
              'Base de nouveau joignable : relais de l’outbox repris',
            );
          }
        })
        .catch((erreur: unknown) => {
          if (!this.baseEnPanne) {
            this.baseEnPanne = true;
            this.journal.error(
              erreur,
              'Relais de l’outbox en échec (base injoignable ?)',
            );
          }
        })
        .finally(() => this.programmer());
    }, this.intervalleMs);
  }
}

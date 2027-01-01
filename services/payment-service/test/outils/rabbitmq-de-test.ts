import { randomUUID } from 'node:crypto';
import { connect, type Channel, type ChannelModel } from 'amqplib';
import { inject } from 'vitest';
import { FILE_MORTE, FILE_REPONSES } from './constantes.js';
import { violations } from './contrats.js';

/**
 * Le rôle d'order-service dans les tests : publier dans commerce.events, lire les réponses.
 * Les messages lus mais destinés à un autre test sont gardés, pour qu'il les retrouve.
 */
export class RabbitmqDeTest {
  private readonly lus = new Map<string, Record<string, unknown>[]>();

  private constructor(
    private readonly connexion: ChannelModel,
    private readonly canal: Channel,
  ) {}

  static async ouvrir(): Promise<RabbitmqDeTest> {
    const r = inject('rabbitmqDeTest');
    const connexion = await connect({
      protocol: 'amqp',
      hostname: r.hote,
      port: r.port,
      username: r.utilisateur,
      password: r.motDePasse,
    });
    return new RabbitmqDeTest(connexion, await connexion.createChannel());
  }

  async fermer(): Promise<void> {
    await this.connexion.close();
  }

  /** Publie un événement conforme à son contrat (vérifié avant l'envoi). */
  publier(
    type: string,
    data: object,
    options: { eventId?: string; correlationId?: string } = {},
  ): string {
    const eventId = options.eventId ?? randomUUID();
    const enveloppe = {
      eventId,
      type,
      version: 1,
      occurredAt: new Date().toISOString(),
      correlationId: options.correlationId ?? `test-${eventId}`,
      data,
    };
    const erreurs = violations(type, enveloppe);
    if (erreurs.length > 0) {
      throw new Error(`Message de test non conforme : ${erreurs.join(', ')}`);
    }
    this.publierBrut(type, Buffer.from(JSON.stringify(enveloppe)));
    return eventId;
  }

  publierBrut(type: string, corps: Buffer): void {
    this.canal.publish('commerce.events', type, corps, {
      persistent: true,
      contentType: 'application/json',
    });
  }

  /** Attend la réponse (paiement.reussi ou paiement.echoue) de cette commande. */
  async attendreReponse(
    commandeId: string,
    delaiMs = 10_000,
  ): Promise<Record<string, unknown>> {
    const limite = Date.now() + delaiMs;
    while (Date.now() < limite) {
      const trouves = this.reponsesLues(commandeId);
      if (trouves.length > 0) {
        return trouves[0];
      }
      await this.lireUnMessage(FILE_REPONSES);
    }
    throw new Error(
      `Aucune réponse pour la commande ${commandeId} en ${delaiMs} ms`,
    );
  }

  /** Toutes les réponses reçues pour cette commande pendant la durée donnée. */
  async reponsesPendant(
    commandeId: string,
    dureeMs: number,
  ): Promise<Record<string, unknown>[]> {
    const limite = Date.now() + dureeMs;
    while (Date.now() < limite) {
      await this.lireUnMessage(FILE_REPONSES);
    }
    return this.reponsesLues(commandeId);
  }

  /** Attend un message de la file morte contenant ce texte. */
  async attendreFileMorte(texte: string, delaiMs = 10_000): Promise<string> {
    return (await this.attendreMessageMort(texte, delaiMs)).contenu;
  }

  /** Idem, avec les en-têtes du message (compteur de tentatives). */
  async attendreMessageMort(
    texte: string,
    delaiMs = 10_000,
  ): Promise<{ contenu: string; entetes: Record<string, unknown> }> {
    const limite = Date.now() + delaiMs;
    while (Date.now() < limite) {
      const message = await this.canal.get(FILE_MORTE, { noAck: true });
      if (
        message !== false &&
        message.content.toString('utf8').includes(texte)
      ) {
        return {
          contenu: message.content.toString('utf8'),
          entetes: (message.properties.headers ?? {}) as Record<
            string,
            unknown
          >,
        };
      }
      if (message === false) {
        await pause(100);
      }
    }
    throw new Error(`Rien dans la file morte contenant ${texte}`);
  }

  private reponsesLues(commandeId: string): Record<string, unknown>[] {
    return this.lus.get(commandeId) ?? [];
  }

  private async lireUnMessage(file: string): Promise<void> {
    const message = await this.canal.get(file, { noAck: true });
    if (message === false) {
      await pause(100);
      return;
    }
    const contenu = JSON.parse(message.content.toString('utf8')) as Record<
      string,
      unknown
    >;
    const commandeId = String(
      (contenu.data as { commandeId?: unknown }).commandeId,
    );
    this.lus.set(commandeId, [...this.reponsesLues(commandeId), contenu]);
  }
}

export function pause(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

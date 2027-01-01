import { Module } from '@nestjs/common';
import { ConnexionRabbitmq } from './connexion-rabbitmq.js';
import { Outbox } from './outbox.js';
import { RegistreIdempotence } from './registre-idempotence.js';
import { RelaisOutbox } from './relais-outbox.js';

/** RabbitMQ, l'outbox et l'idempotence : l'outillage de messagerie, sans règle métier. */
@Module({
  providers: [ConnexionRabbitmq, Outbox, RegistreIdempotence, RelaisOutbox],
  exports: [ConnexionRabbitmq, Outbox, RegistreIdempotence],
})
export class MessagerieModule {}

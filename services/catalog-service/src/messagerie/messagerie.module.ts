import { Module } from '@nestjs/common';
import { ConnexionRabbitmq } from './connexion-rabbitmq.js';
import { Outbox } from './outbox.js';
import { RelaisOutbox } from './relais-outbox.js';

/** Publication des événements du catalogue par une outbox (ADR-0008), sans règle métier. */
@Module({
  providers: [ConnexionRabbitmq, Outbox, RelaisOutbox],
  exports: [Outbox],
})
export class MessagerieModule {}

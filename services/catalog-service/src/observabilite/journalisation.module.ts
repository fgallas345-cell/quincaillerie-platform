import { DynamicModule, Module } from '@nestjs/common';
import { LoggerModule } from 'nestjs-pino';
import type { DestinationStream } from 'pino';
import {
  creerParametresJournal,
  lireOptionsJournal,
} from './journalisation.js';

/**
 * Journalisation JSON avec correlationId. `pourTests(flux)` permet aux tests de lire les
 * logs produits, en les écrivant dans un flux en mémoire.
 */
@Module({})
export class JournalisationModule {
  static forRoot(): DynamicModule {
    return {
      module: JournalisationModule,
      imports: [
        LoggerModule.forRootAsync({
          useFactory: () =>
            creerParametresJournal(lireOptionsJournal(process.env)),
        }),
      ],
    };
  }

  static pourTests(destination: DestinationStream): DynamicModule {
    return {
      module: JournalisationModule,
      imports: [
        LoggerModule.forRoot(
          creerParametresJournal({
            format: 'ecs',
            niveau: 'info',
            destination,
          }),
        ),
      ],
    };
  }
}

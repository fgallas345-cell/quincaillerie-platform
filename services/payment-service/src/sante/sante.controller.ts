import { Controller, Get } from '@nestjs/common';
import { ApiExcludeController } from '@nestjs/swagger';
import {
  HealthCheck,
  HealthCheckService,
  TypeOrmHealthIndicator,
} from '@nestjs/terminus';

/**
 * Sondes de santé, aux mêmes adresses que dans les services Spring Boot (Spring Boot Actuator).
 *
 * Docker et Kubernetes ne lisent que le code HTTP : 200 = en bonne santé,
 * 503 = pas en bonne santé. Le corps JSON sert aux humains.
 *
 * - liveness  : « le processus est-il vivant ? » Sinon, on le redémarre. Ne dépend
 *               jamais de la base : une base en panne ne doit pas faire redémarrer le
 *               service en boucle.
 * - readiness : « peut-il recevoir du trafic ? » Non si la base ne répond pas.
 */
// Hors de la documentation OpenAPI, comme l'actuator des services Spring Boot : ce n'est
// pas une route métier.
@ApiExcludeController()
@Controller('actuator/health')
export class SanteController {
  constructor(
    private readonly sante: HealthCheckService,
    private readonly base: TypeOrmHealthIndicator,
  ) {}

  @Get()
  @HealthCheck()
  general() {
    return this.sante.check([() => this.base.pingCheck('db')]);
  }

  @Get('liveness')
  @HealthCheck()
  vie() {
    return this.sante.check([]);
  }

  @Get('readiness')
  @HealthCheck()
  disponibilite() {
    // pingCheck exécute « SELECT 1 » ; au-delà d'une seconde, la base est jugée absente.
    return this.sante.check([
      () => this.base.pingCheck('db', { timeout: 1000 }),
    ]);
  }
}

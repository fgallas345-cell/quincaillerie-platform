import { Controller, Get } from '@nestjs/common';
import { HealthCheck, HealthCheckService } from '@nestjs/terminus';

/**
 * Sondes de santé, aux mêmes adresses que dans order-service (Spring Boot Actuator).
 *
 * Docker et Kubernetes ne lisent que le code HTTP : 200 = en bonne santé,
 * 503 = pas en bonne santé. Le corps JSON sert aux humains.
 *
 * - liveness  : « le processus est-il vivant ? » Sinon, on le redémarre. Ne dépend
 *               jamais de la base : une base en panne ne doit pas faire redémarrer le
 *               service en boucle.
 * - readiness : « peut-il recevoir du trafic ? » Dépendra de la base à l'étape 2.
 */
@Controller('actuator/health')
export class SanteController {
  constructor(private readonly sante: HealthCheckService) {}

  @Get()
  @HealthCheck()
  general() {
    return this.sante.check([]);
  }

  @Get('liveness')
  @HealthCheck()
  vie() {
    return this.sante.check([]);
  }

  @Get('readiness')
  @HealthCheck()
  disponibilite() {
    return this.sante.check([]);
  }
}

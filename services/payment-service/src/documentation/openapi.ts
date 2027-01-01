import { STATUS_CODES } from 'node:http';
import { INestApplication, applyDecorators } from '@nestjs/common';
import {
  ApiHeader,
  ApiProperty,
  ApiPropertyOptional,
  ApiResponse,
  DocumentBuilder,
  SwaggerModule,
  getSchemaPath,
} from '@nestjs/swagger';

/** Schéma documenté d'une réponse d'erreur (RFC 9457), le même que les autres services. */
export class ErreurChampVue {
  @ApiProperty({ example: 'commandeId' })
  champ: string;

  @ApiProperty({ example: 'commandeId must be a UUID' })
  message: string;
}

export class ProblemeVue {
  @ApiProperty({
    example: 'https://api.quincaillerie.example/problemes/donnees-invalides',
  })
  type: string;

  @ApiProperty({ example: 'Données invalides' })
  title: string;

  @ApiProperty({ example: 400 })
  status: number;

  @ApiProperty({ example: 'La requête contient des données invalides.' })
  detail: string;

  @ApiProperty({ example: '/api/v1/paiements' })
  instance: string;

  @ApiProperty({
    description: 'À communiquer au support pour retrouver les logs',
  })
  correlationId: string;

  @ApiPropertyOptional({ type: [ErreurChampVue] })
  erreurs?: ErreurChampVue[];
}

/** Documente les réponses d'erreur possibles d'une route, au format Problem Details. */
export function ApiProblemes(...statuts: number[]) {
  return applyDecorators(
    ...statuts.map((status) =>
      ApiResponse({
        status,
        description: STATUS_CODES[status],
        content: {
          'application/problem+json': {
            schema: { $ref: getSchemaPath(ProblemeVue) },
          },
        },
      }),
    ),
  );
}

/** PROVISOIRE (jusqu'au lot 5) : l'en-tête X-Role, remplacé ensuite par le JWT. */
export function ApiRoleGerant() {
  return ApiHeader({
    name: 'X-Role',
    required: true,
    description:
      'PROVISOIRE : rôle de l’appelant, remplacé par le JWT au lot 5.',
    schema: { type: 'string', enum: ['GERANT'], example: 'GERANT' },
  });
}

/**
 * Publie la documentation OpenAPI, aux mêmes adresses que les autres services :
 * - /v3/api-docs : la description en JSON (pour les outils, les générateurs de clients) ;
 * - /swagger-ui  : l'interface web pour lire et essayer l'API.
 * Elle est tirée du code (décorateurs), donc ne peut pas diverger de ce qu'il fait.
 */
export function configurerOpenApi(app: INestApplication): void {
  const description = new DocumentBuilder()
    .setTitle('payment-service')
    .setVersion('v1')
    .setDescription(
      'Paiements Mobile Money simulés et remboursements de la quincaillerie. ' +
        'Les erreurs suivent le format Problem Details (RFC 9457).',
    )
    .build();
  const document = SwaggerModule.createDocument(app, description, {
    extraModels: [ProblemeVue],
  });
  SwaggerModule.setup('swagger-ui', app, document, {
    jsonDocumentUrl: 'v3/api-docs',
  });
}

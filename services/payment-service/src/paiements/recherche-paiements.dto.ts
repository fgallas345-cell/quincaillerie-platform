import { ApiProperty } from '@nestjs/swagger';
import { IsUUID } from 'class-validator';

/** Paramètres de GET /paiements : la commande dont on veut les paiements. */
export class RecherchePaiementsDto {
  @ApiProperty({
    format: 'uuid',
    example: '7f3dd6fb-e1c4-411a-b3a1-c347add01574',
  })
  @IsUUID()
  commandeId: string;
}

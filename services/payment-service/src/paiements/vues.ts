import { ApiProperty } from '@nestjs/swagger';
import type { Paiement, StatutPaiement } from './paiement.entity.js';
import type { Remboursement } from './remboursement.entity.js';

/** Ce que l'API montre d'un remboursement. */
export class RemboursementVue {
  @ApiProperty({ format: 'uuid' })
  id: string;

  @ApiProperty({ example: 9000, description: 'En FCFA' })
  montant: number;

  @ApiProperty({ example: 'Remboursement demandé par order-service' })
  motif: string;

  @ApiProperty()
  creeLe: string;

  static de(remboursement: Remboursement): RemboursementVue {
    return {
      id: remboursement.id,
      montant: remboursement.montant,
      motif: remboursement.motif,
      creeLe: remboursement.creeLe.toISOString(),
    };
  }
}

/** Ce que l'API montre d'un paiement : jamais le numéro complet. */
export class PaiementVue {
  @ApiProperty({ format: 'uuid' })
  id: string;

  @ApiProperty({ format: 'uuid' })
  commandeId: string;

  @ApiProperty({ example: 9000, description: 'En FCFA' })
  montant: number;

  @ApiProperty({
    example: '*******01',
    description: 'Seuls les 2 derniers chiffres',
  })
  telephone: string;

  @ApiProperty({ enum: ['EN_ATTENTE', 'REUSSI', 'ECHOUE', 'REMBOURSE'] })
  statut: StatutPaiement;

  @ApiProperty({ nullable: true, type: String, example: null })
  motif: string | null;

  @ApiProperty()
  creeLe: string;

  @ApiProperty()
  modifieLe: string;

  @ApiProperty({ nullable: true, type: RemboursementVue })
  remboursement: RemboursementVue | null;

  static de(
    paiement: Paiement,
    remboursement: Remboursement | null,
  ): PaiementVue {
    return {
      id: paiement.id,
      commandeId: paiement.commandeId,
      montant: paiement.montant,
      telephone: paiement.telephoneMasque,
      statut: paiement.statut,
      motif: paiement.motif,
      creeLe: paiement.creeLe.toISOString(),
      modifieLe: paiement.modifieLe.toISOString(),
      remboursement:
        remboursement === null ? null : RemboursementVue.de(remboursement),
    };
  }
}

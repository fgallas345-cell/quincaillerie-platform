import { ApiPropertyOptional } from '@nestjs/swagger';
import { Transform, Type } from 'class-transformer';
import {
  ArrayMaxSize,
  IsBoolean,
  IsInt,
  IsOptional,
  IsString,
  IsUUID,
  Matches,
  Max,
  MaxLength,
  Min,
} from 'class-validator';

/**
 * Paramètres de `GET /api/v1/produits` (EF-01).
 *
 * Les paramètres d'URL arrivent toujours en texte : `@Type(() => Number)` et les
 * `@Transform` les convertissent AVANT la validation.
 */
export class RechercheProduitsDto {
  /** Mot cherché dans le nom, sans tenir compte des majuscules : « marteau ». */
  @ApiPropertyOptional({
    description: 'Mot cherché dans le nom',
    example: 'marteau',
  })
  @IsOptional()
  @IsString()
  @MaxLength(100)
  recherche?: string;

  /** Code de la catégorie : « outillage ». */
  @ApiPropertyOptional({
    description: 'Code de la catégorie',
    example: 'outillage',
  })
  @IsOptional()
  @Matches(/^[a-z0-9-]{2,50}$/, {
    message: 'categorie doit être un code comme « outillage »',
  })
  categorie?: string;

  /**
   * Plusieurs produits par identifiant, en un seul appel : `?ids=a,b,c`. Utilisé par
   * order-service pour lire les prix (lot 3). Renvoie aussi les produits désactivés.
   */
  @ApiPropertyOptional({
    description:
      'Identifiants séparés par des virgules (50 au plus) ; renvoie aussi les désactivés',
    type: String,
  })
  @IsOptional()
  @Transform(({ value }) =>
    typeof value === 'string' ? value.split(',').filter(Boolean) : value,
  )
  @ArrayMaxSize(50)
  @IsUUID('all', { each: true })
  ids?: string[];

  /** Réservé au gérant : voir aussi les produits désactivés (back-office). */
  @ApiPropertyOptional({
    description: 'Gérant seulement : inclure les produits désactivés',
  })
  @IsOptional()
  @Transform(({ value }) =>
    value === 'true' ? true : value === 'false' ? false : value,
  )
  @IsBoolean()
  inclureInactifs?: boolean;

  @ApiPropertyOptional({ default: 0, minimum: 0 })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(0)
  page: number = 0;

  /** 20 par défaut (cahier des charges : résultats paginés par 20), 100 au plus. */
  @ApiPropertyOptional({ default: 20, minimum: 1, maximum: 100 })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(100)
  taille: number = 20;
}

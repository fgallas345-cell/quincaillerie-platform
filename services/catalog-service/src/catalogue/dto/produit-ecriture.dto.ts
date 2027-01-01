import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { Transform } from 'class-transformer';
import {
  IsBoolean,
  IsInt,
  IsNotEmpty,
  IsOptional,
  IsString,
  Matches,
  Max,
  MaxLength,
  Min,
  ValidateIf,
} from 'class-validator';

/** Un prix au-delà de 100 millions de FCFA est certainement une erreur de saisie. */
const PRIX_MAX = 100_000_000;

const sansEspacesAutour = ({ value }: { value: unknown }) =>
  typeof value === 'string' ? value.trim() : value;

/** Corps de `POST /api/v1/produits` (EF-02, réservé au gérant). */
export class CreerProduitDto {
  /** Référence commerciale unique, en majuscules : « MRT-500 ». */
  @ApiProperty({ example: 'MRT-500', pattern: '^[A-Z0-9-]{3,50}$' })
  @Matches(/^[A-Z0-9-]{3,50}$/, {
    message:
      'reference doit contenir 3 à 50 caractères : majuscules, chiffres et tirets',
  })
  reference: string;

  @ApiProperty({ example: 'Marteau de charpentier 500 g', maxLength: 200 })
  @Transform(sansEspacesAutour)
  @IsString()
  @IsNotEmpty()
  @MaxLength(200)
  nom: string;

  @ApiPropertyOptional({ maxLength: 2000 })
  @IsOptional()
  @Transform(sansEspacesAutour)
  @IsString()
  @MaxLength(2000)
  description?: string;

  @ApiProperty({
    description: 'Prix unitaire en FCFA, entier',
    example: 4500,
    minimum: 0,
    maximum: PRIX_MAX,
  })
  @IsInt()
  @Min(0)
  @Max(PRIX_MAX)
  prix: number;

  @ApiProperty({ description: 'Code de la catégorie', example: 'outillage' })
  @Matches(/^[a-z0-9-]{2,50}$/, {
    message: 'categorie doit être un code comme « outillage »',
  })
  categorie: string;
}

/**
 * Corps de `PATCH /api/v1/produits/{id}` : seuls les champs présents sont modifiés.
 *
 * `version` est obligatoire : c'est la version lue par le gérant. Si quelqu'un a modifié
 * le produit entre-temps, la version en base a changé et la modification est refusée
 * (409) au lieu d'écraser en silence le travail de l'autre (verrou optimiste).
 */
export class ModifierProduitDto {
  @ApiProperty({ description: 'Version lue (verrou optimiste)', example: 1 })
  @IsInt()
  @Min(1)
  version: number;

  @ApiPropertyOptional({ maxLength: 200 })
  @IsOptional()
  @Transform(sansEspacesAutour)
  @IsString()
  @IsNotEmpty()
  @MaxLength(200)
  nom?: string;

  @ApiPropertyOptional({
    type: String,
    nullable: true,
    description: 'null efface la description',
  })
  @ValidateIf((_objet, valeur) => valeur !== null && valeur !== undefined)
  @Transform(sansEspacesAutour)
  @IsString()
  @MaxLength(2000)
  description?: string | null;

  @ApiPropertyOptional({
    description: 'Prix unitaire en FCFA',
    minimum: 0,
    maximum: PRIX_MAX,
  })
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(PRIX_MAX)
  prix?: number;

  @ApiPropertyOptional({ example: 'jardin' })
  @IsOptional()
  @Matches(/^[a-z0-9-]{2,50}$/, {
    message: 'categorie doit être un code comme « outillage »',
  })
  categorie?: string;

  @ApiPropertyOptional({ description: 'false désactive le produit (EF-02)' })
  @IsOptional()
  @IsBoolean()
  actif?: boolean;
}

import { randomUUID } from 'node:crypto';
import { Injectable, Logger } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { QueryFailedError, Repository } from 'typeorm';
import { Outbox } from '../messagerie/outbox.js';
import { ErreurMetier } from '../erreurs/erreur-metier.js';
import { Categorie } from './categorie.entity.js';
import {
  CreerProduitDto,
  ModifierProduitDto,
} from './dto/produit-ecriture.dto.js';
import { RechercheProduitsDto } from './dto/recherche-produits.dto.js';
import { Produit } from './produit.entity.js';
import { motifRecherche } from './recherche.js';
import { Page, ProduitVue, vueProduit } from './vues.js';

/** Code d'erreur PostgreSQL « violation d'unicité ». */
const VIOLATION_UNICITE = '23505';

/** Règles métier du catalogue : recherche (EF-01) et gestion par le gérant (EF-02). */
@Injectable()
export class ProduitsService {
  private readonly journal = new Logger(ProduitsService.name);

  constructor(
    @InjectRepository(Produit) private readonly produits: Repository<Produit>,
    @InjectRepository(Categorie)
    private readonly categories: Repository<Categorie>,
    private readonly outbox: Outbox,
  ) {}

  /**
   * Recherche paginée. Sans `ids`, seuls les produits actifs sont renvoyés, sauf si le
   * gérant demande aussi les inactifs. Avec `ids`, tous les produits demandés sont
   * renvoyés, actifs ou non, en une seule page : order-service doit pouvoir dire
   * « désactivé » plutôt que « inconnu ».
   */
  async rechercher(
    criteres: RechercheProduitsDto,
    inclureInactifs: boolean,
  ): Promise<Page<ProduitVue>> {
    const requete = this.produits
      .createQueryBuilder('p')
      .innerJoinAndSelect('p.categorie', 'c');

    let { page, taille } = criteres;
    if (criteres.ids !== undefined) {
      requete.andWhere('p.id IN (:...ids)', { ids: criteres.ids });
      page = 0;
      taille = Math.max(criteres.ids.length, 1);
    } else {
      if (!inclureInactifs) {
        requete.andWhere('p.actif = true');
      }
      if (criteres.categorie !== undefined) {
        requete.andWhere('c.code = :categorie', {
          categorie: criteres.categorie,
        });
      }
      if (
        criteres.recherche !== undefined &&
        criteres.recherche.trim() !== ''
      ) {
        // lower(p.nom) LIKE : la même expression que l'index ix_produit_nom_trgm,
        // pour que PostgreSQL puisse l'utiliser. Le mot est passé en paramètre (:motif),
        // jamais collé dans le SQL : pas d'injection SQL possible.
        requete.andWhere(`lower(p.nom) LIKE :motif ESCAPE '\\'`, {
          motif: motifRecherche(criteres.recherche),
        });
      }
    }

    // Tri complet (nom, puis id) : sans départage, deux produits de même nom pourraient
    // changer d'ordre d'une page à l'autre, et apparaître deux fois ou pas du tout.
    const [trouves, total] = await requete
      .orderBy('p.nom', 'ASC')
      .addOrderBy('p.id', 'ASC')
      .skip(page * taille)
      .take(taille)
      .getManyAndCount();

    return {
      contenu: trouves.map(vueProduit),
      page,
      taille,
      totalElements: total,
      totalPages: Math.ceil(total / taille),
    };
  }

  async trouver(id: string): Promise<ProduitVue> {
    return vueProduit(await this.chargerOuEchouer(id));
  }

  /**
   * Crée le produit ET écrit produit.cree dans l'outbox, dans la MÊME transaction (ADR-0008) :
   * inventory-service créera sa ligne de stock. Soit les deux sont enregistrés, soit aucun.
   *
   * @param correlationId celui de la requête HTTP : il suit l'événement jusqu'à inventory-service
   */
  async creer(
    demande: CreerProduitDto,
    correlationId: string,
  ): Promise<ProduitVue> {
    const categorie = await this.categorieOuEchouer(demande.categorie);
    const id = randomUUID();
    try {
      await this.produits.manager.transaction(async (manager) => {
        await manager.getRepository(Produit).insert({
          id,
          reference: demande.reference,
          nom: demande.nom,
          description: demande.description ?? null,
          prix: demande.prix,
          categorieId: categorie.id,
          actif: true,
        });
        await this.outbox.enregistrer(
          manager,
          'produit.cree',
          { produitId: id, reference: demande.reference },
          correlationId,
        );
      });
    } catch (erreur) {
      if (violeUnicite(erreur, 'uk_produit_reference')) {
        throw ErreurMetier.referenceDejaUtilisee(demande.reference);
      }
      throw erreur;
    }
    this.journal.log(`Produit créé : ${id} (${demande.reference})`);
    return this.trouver(id);
  }

  /**
   * Modifie seulement les champs envoyés, à condition que la version n'ait pas changé
   * depuis la lecture (verrou optimiste). Un seul UPDATE … WHERE id = ? AND version = ? :
   * la vérification et l'écriture sont atomiques, aucune autre requête ne peut se glisser
   * entre les deux.
   */
  async modifier(id: string, demande: ModifierProduitDto): Promise<ProduitVue> {
    const { version, categorie: codeCategorie, ...tous } = demande;
    // Les propriétés optionnelles d'une classe (nom?: string) existent quand même sur
    // l'objet, avec la valeur undefined (champs de classe du JavaScript moderne) : on ne
    // garde que celles qui ont vraiment été envoyées. null reste une valeur (effacer).
    const champs = Object.fromEntries(
      Object.entries(tous).filter(([, valeur]) => valeur !== undefined),
    );
    if (Object.keys(champs).length === 0 && codeCategorie === undefined) {
      throw ErreurMetier.donneesInvalides(
        'Aucun champ à modifier : envoyer au moins nom, description, prix, categorie ou actif.',
      );
    }
    const valeurs: Partial<Produit> = { ...champs };
    if (codeCategorie !== undefined) {
      valeurs.categorieId = (await this.categorieOuEchouer(codeCategorie)).id;
    }

    const resultat = await this.produits
      .createQueryBuilder()
      .update(Produit)
      .set({
        ...valeurs,
        version: () => 'version + 1',
        modifieLe: () => 'now()',
      })
      .where('id = :id AND version = :version', { id, version })
      .execute();

    if (resultat.affected === 0) {
      const actuel = await this.chargerOuEchouer(id);
      throw ErreurMetier.versionPerimee(actuel.version, version);
    }
    this.journal.log(`Produit modifié : ${id}`);
    return this.trouver(id);
  }

  private async chargerOuEchouer(id: string): Promise<Produit> {
    const produit = await this.produits.findOne({
      where: { id },
      relations: { categorie: true },
    });
    if (produit === null) {
      throw ErreurMetier.produitIntrouvable(id);
    }
    return produit;
  }

  /** Une catégorie inconnue est une donnée invalide (400), pas une ressource absente. */
  private async categorieOuEchouer(code: string): Promise<Categorie> {
    const categorie = await this.categories.findOneBy({ code });
    if (categorie === null) {
      throw ErreurMetier.categorieInconnue(code);
    }
    return categorie;
  }
}

function violeUnicite(erreur: unknown, contrainte: string): boolean {
  if (!(erreur instanceof QueryFailedError)) {
    return false;
  }
  const cause = erreur.driverError as { code?: string; constraint?: string };
  return cause.code === VIOLATION_UNICITE && cause.constraint === contrainte;
}

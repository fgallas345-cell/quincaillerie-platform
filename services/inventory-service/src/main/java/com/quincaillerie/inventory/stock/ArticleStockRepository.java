package com.quincaillerie.inventory.stock;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Accès au stock des produits (Spring Data génère l'implémentation). */
public interface ArticleStockRepository extends JpaRepository<ArticleStock, UUID> {

    /** EF-14 : les articles dont le disponible est strictement sous leur seuil d'alerte. */
    @Query("SELECT a FROM ArticleStock a WHERE (a.quantitePhysique - a.quantiteReservee) < a.seuilAlerte")
    Page<ArticleStock> findSousLeSeuil(Pageable page);
}

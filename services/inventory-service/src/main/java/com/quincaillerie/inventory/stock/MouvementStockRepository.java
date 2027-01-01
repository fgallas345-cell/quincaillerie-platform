package com.quincaillerie.inventory.stock;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

/** L'historique des mouvements, les plus récents d'abord. */
public interface MouvementStockRepository extends JpaRepository<MouvementStock, UUID> {

    List<MouvementStock> findByProduitIdOrderBySurvenuLeDesc(UUID produitId, Limit limite);
}

package com.quincaillerie.inventory.stock;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Accès au stock des produits (Spring Data génère l'implémentation). */
public interface ArticleStockRepository extends JpaRepository<ArticleStock, UUID> {
}

package com.quincaillerie.order.commande.domaine;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Accès aux commandes. Spring Data génère l'implémentation à partir des noms de méthodes :
 * {@code findByClientId} devient {@code WHERE client_id = ?}.
 */
public interface CommandeRepository extends JpaRepository<Commande, UUID> {

    Optional<Commande> findByClientIdAndIdempotencyKey(String clientId, String idempotencyKey);

    /** Charge les lignes dans la même requête (jointure) pour éviter une requête de plus. */
    @EntityGraph(attributePaths = "lignes")
    Optional<Commande> findWithLignesById(UUID id);

    Page<Commande> findByClientId(String clientId, Pageable pageable);

    /** Les commandes en attente de paiement dont l'échéance est passée (index ix_commande_expiration). */
    @Query("""
            SELECT c.id FROM Commande c
            WHERE c.statut = com.quincaillerie.order.commande.domaine.StatutCommande.STOCK_RESERVE
              AND c.expireLe <= :maintenant
            ORDER BY c.expireLe
            """)
    List<UUID> findIdsPaiementExpire(Instant maintenant, Limit limite);
}

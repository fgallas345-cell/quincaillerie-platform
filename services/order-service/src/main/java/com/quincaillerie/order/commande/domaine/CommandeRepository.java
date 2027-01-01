package com.quincaillerie.order.commande.domaine;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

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
}

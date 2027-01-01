package com.quincaillerie.inventory.stock;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Accès aux réservations (Spring Data génère l'implémentation). */
public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    Optional<Reservation> findByCommandeId(UUID commandeId);
}

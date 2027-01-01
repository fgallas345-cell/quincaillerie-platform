package com.quincaillerie.inventory.evenements;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageSortantRepository extends JpaRepository<MessageSortant, UUID> {

    /** Les messages en attente, dans l'ordre d'écriture (index partiel ix_outbox_en_attente). */
    List<MessageSortant> findByPublieLeIsNullOrderByNumeroAsc(Limit limite);

    long countByPublieLeIsNull();
}

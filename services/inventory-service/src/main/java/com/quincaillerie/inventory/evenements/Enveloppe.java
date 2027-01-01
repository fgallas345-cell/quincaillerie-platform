package com.quincaillerie.inventory.evenements;

import java.time.Instant;
import java.util.UUID;

/**
 * L'enveloppe commune à tous les événements : exactement les champs du contrat
 * {@code contracts/evenements/enveloppe.schema.json}. Un test vérifie chaque événement publié
 * contre ce contrat.
 *
 * @param eventId       identifiant unique du message (idempotence des consommateurs)
 * @param type          nom de l'événement, aussi clé de routage RabbitMQ
 * @param version       version du contenu « data »
 * @param occurredAt    date du fait, en UTC
 * @param correlationId identifiant commun à tous les logs et messages d'une commande
 * @param data          contenu propre au type d'événement
 */
public record Enveloppe(UUID eventId, String type, int version, Instant occurredAt, String correlationId,
                        Object data) {
}

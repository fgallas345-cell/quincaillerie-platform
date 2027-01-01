package com.quincaillerie.order;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Vérifie le schéma créé par Flyway, sur un vrai PostgreSQL.
 *
 * <p>Les contraintes de la base sont la dernière ligne de défense : même si le code Java
 * a un bug, la base refuse une donnée invalide. Ces tests prouvent qu'elles existent.
 * {@code @Transactional} annule chaque test à la fin : la base reste vide entre deux tests.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
@Transactional
class SchemaBaseDeDonneesTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void toutesLesMigrationsSontAppliqueesDansLOrdre() {
        var versions = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);

        assertThat(versions).containsExactly("1", "2", "3", "4", "5");
    }

    @Test
    void lesTablesDeLaCommandeExistent() {
        var tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
                String.class);

        assertThat(tables).contains("commande", "ligne_commande", "historique_statut");
    }

    @Test
    void uneCommandeValideEstAcceptee() {
        insererCommande(UUID.randomUUID(), "client-1", "EN_ATTENTE", "cle-1");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM commande", Integer.class)).isEqualTo(1);
    }

    @Test
    void unStatutInconnuEstRefuse() {
        assertThatThrownBy(() -> insererCommande(UUID.randomUUID(), "client-1", "PERDUE", "cle-1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_commande_statut");
    }

    @Test
    void laMemeCleIdempotenceEstRefuseePourLeMemeClient() {
        insererCommande(UUID.randomUUID(), "client-1", "EN_ATTENTE", "cle-1");

        assertThatThrownBy(() -> insererCommande(UUID.randomUUID(), "client-1", "EN_ATTENTE", "cle-1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_commande_client_idempotency");
    }

    @Test
    void laMemeCleIdempotenceEstPermiseEntreDeuxClients() {
        insererCommande(UUID.randomUUID(), "client-1", "EN_ATTENTE", "cle-1");
        insererCommande(UUID.randomUUID(), "client-2", "EN_ATTENTE", "cle-1");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM commande", Integer.class)).isEqualTo(2);
    }

    @Test
    void uneQuantiteNulleEstRefusee() {
        UUID commandeId = UUID.randomUUID();
        insererCommande(commandeId, "client-1", "EN_ATTENTE", "cle-1");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO ligne_commande (id, commande_id, produit_id, nom_produit, prix_unitaire, quantite)
                VALUES (?, ?, ?, 'Marteau', 4500, 0)
                """, UUID.randomUUID(), commandeId, UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_ligne_quantite_positive");
    }

    private void insererCommande(UUID id, String clientId, String statut, String cle) {
        OffsetDateTime maintenant = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update("""
                INSERT INTO commande (id, client_id, statut, telephone, montant_total,
                                      idempotency_key, empreinte_requete, cree_le, modifie_le)
                VALUES (?, ?, ?, '770000001', 0, ?, repeat('0', 64), ?, ?)
                """, id, clientId, statut, cle, maintenant, maintenant);
    }
}

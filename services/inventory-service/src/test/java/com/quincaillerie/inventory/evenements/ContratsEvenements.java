package com.quincaillerie.inventory.evenements;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;

/**
 * Vérifie un événement contre son contrat, lu dans {@code contracts/evenements/} à la racine du
 * dépôt : le MÊME fichier que celui utilisé par les consommateurs et par la vérification des
 * contrats (cahier des charges : « format des événements vérifié des deux côtés »).
 */
public final class ContratsEvenements {

    /** L'adresse ($id) des schémas : une adresse d'exemple, qui n'existe pas sur Internet. */
    private static final String BASE = "https://api.quincaillerie.example/contrats/evenements/";

    /** Maven lance les tests depuis services/inventory-service : les contrats sont deux niveaux plus haut. */
    private static final Path DOSSIER = Path.of("..", "..", "contracts", "evenements").toAbsolutePath().normalize();

    /**
     * Les schémas sont lus ICI, sur disque, et donnés au validateur en mémoire, chacun à son
     * adresse. Le validateur n'a ainsi rien à résoudre ni à télécharger : un test ne dépend
     * jamais d'Internet (et l'adresse d'exemple n'y existe pas).
     */
    private static final SchemaRegistry REGISTRE = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            registre -> registre
                    .schemaLoader(chargeur -> chargeur
                            .resourceLoaders(ressources -> ressources.resources(schemasDuDepot()))
                            .fetchRemoteResources(false))
                    // En JSON Schema 2020-12, « format » (uuid, date-time) n'est qu'une annotation :
                    // sans ce réglage, un eventId « pas-un-uuid » passerait.
                    .schemaRegistryConfig(SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

    private ContratsEvenements() {
    }

    /** Les violations du contrat de ce type d'événement ; liste vide si le message est conforme. */
    public static List<String> violations(String type, String json) {
        var schema = REGISTRE.getSchema(SchemaLocation.of(BASE + type + ".v1.schema.json"));
        return schema.validate(json, InputFormat.JSON).stream()
                .map(erreur -> erreur.getInstanceLocation() + " : " + erreur.getMessage())
                .toList();
    }

    /** Adresse du schéma → son contenu, pour tous les *.schema.json de contracts/evenements. */
    private static Map<String, String> schemasDuDepot() {
        try (Stream<Path> fichiers = Files.list(DOSSIER)) {
            return fichiers
                    .filter(fichier -> fichier.getFileName().toString().endsWith(".schema.json"))
                    .collect(Collectors.toUnmodifiableMap(
                            fichier -> BASE + fichier.getFileName(),
                            ContratsEvenements::lire));
        } catch (IOException e) {
            throw new UncheckedIOException("Contrats introuvables dans " + DOSSIER, e);
        }
    }

    private static String lire(Path fichier) {
        try {
            return Files.readString(fichier);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

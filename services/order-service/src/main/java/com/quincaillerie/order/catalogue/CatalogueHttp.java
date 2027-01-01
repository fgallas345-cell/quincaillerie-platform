package com.quincaillerie.order.catalogue;

import java.net.http.HttpClient;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.quincaillerie.order.web.FiltreCorrelationId;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Le catalogue réel : un appel HTTP à catalog-service, {@code GET /api/v1/produits?ids=a,b,c}.
 *
 * <p>C'est le seul appel direct entre deux services de la plateforme (cahier des charges).
 * Il remplace le catalogue en mémoire du lot 1 sans que le code métier change : le service
 * de commande ne connaît que l'interface {@link Catalogue}.
 *
 * <ul>
 *   <li>Un seul appel pour tous les produits de la commande, et non un par ligne.</li>
 *   <li>Délais bornés : 1 s pour se connecter, 2 s pour répondre. Sans délai, un catalogue
 *       bloqué bloquerait les commandes indéfiniment.</li>
 *   <li>Le X-Correlation-Id de la requête en cours est transmis : les logs des deux services
 *       se retrouvent avec le même identifiant.</li>
 *   <li>Panne, délai dépassé, erreur 5xx : {@link CatalogueIndisponibleException} (503).</li>
 *   <li>Disjoncteur ({@link DisjoncteurCatalogueConfig}) : après trop d'échecs, 503 immédiat
 *       sans même appeler le catalogue, puis appels d'essai pour savoir s'il est revenu.</li>
 * </ul>
 */
@Component
public class CatalogueHttp implements Catalogue {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogueHttp.class);

    private final RestClient client;
    private final CircuitBreaker disjoncteur;

    public CatalogueHttp(RestClient.Builder constructeur, ProprietesCatalogue proprietes,
                         CircuitBreaker disjoncteur) {
        this.disjoncteur = disjoncteur;
        HttpClient clientJdk = HttpClient.newBuilder()
                .connectTimeout(proprietes.delaiConnexion())
                // HTTP/1.1 : catalog-service (Node) ne parle pas HTTP/2 en clair ; sans ce
                // réglage, chaque appel commencerait par une négociation inutile.
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        var fabrique = new JdkClientHttpRequestFactory(clientJdk);
        fabrique.setReadTimeout(proprietes.delaiReponse());

        this.client = constructeur
                .baseUrl(proprietes.url().toString())
                .requestFactory(fabrique)
                // Ajouté à chaque appel : le correlationId de la requête en cours (MDC).
                .requestInterceptor((requete, corps, execution) -> {
                    String correlationId = MDC.get(FiltreCorrelationId.CLE_MDC);
                    if (correlationId != null) {
                        requete.getHeaders().set(FiltreCorrelationId.EN_TETE, correlationId);
                    }
                    return execution.execute(requete, corps);
                })
                .build();
    }

    /** Ce qu'order-service lit dans la réponse ; les autres champs sont ignorés. */
    record ProduitRecu(UUID id, String nom, long prix, boolean actif) {
    }

    record PageRecue(List<ProduitRecu> contenu) {
    }

    @Override
    public Map<UUID, ProduitCatalogue> trouverProduits(Collection<UUID> ids) {
        Set<UUID> demandes = Set.copyOf(ids);
        if (demandes.isEmpty()) {
            return Map.of();
        }
        PageRecue page = appeler(demandes);
        return page.contenu().stream()
                // Par prudence, on ne garde que ce qu'on a demandé.
                .filter(produit -> demandes.contains(produit.id()))
                .map(produit -> new ProduitCatalogue(produit.id(), produit.nom(), produit.prix(), produit.actif()))
                .collect(Collectors.toUnmodifiableMap(ProduitCatalogue::id, Function.identity()));
    }

    /** L'appel, à travers le disjoncteur, avec la traduction des pannes en 503. */
    private PageRecue appeler(Set<UUID> ids) {
        String liste = ids.stream().map(UUID::toString).sorted().collect(Collectors.joining(","));
        try {
            // Le disjoncteur décide s'il laisse passer l'appel, et compte son résultat.
            return disjoncteur.executeSupplier(() -> appelHttp(liste));
        } catch (CallNotPermittedException e) {
            // Disjoncteur ouvert : aucun appel réseau, réponse en quelques millisecondes.
            LOG.atWarn().log("Catalogue non appelé : disjoncteur ouvert");
            throw new CatalogueIndisponibleException(e);
        } catch (ResourceAccessException e) {
            // Connexion refusée, nom inconnu, délai dépassé : le catalogue est injoignable.
            LOG.atWarn().addKeyValue("cause", e.getMostSpecificCause().toString())
                    .log("Catalogue injoignable");
            throw new CatalogueIndisponibleException(e);
        } catch (HttpServerErrorException e) {
            // 5xx : le catalogue répond, mais ne peut pas servir la demande (base coupée...).
            LOG.atWarn().addKeyValue("statut", e.getStatusCode().value())
                    .log("Catalogue en erreur");
            throw new CatalogueIndisponibleException(e);
        }
        // Une 4xx n'est PAS attrapée : elle voudrait dire que NOTRE requête est fausse (un
        // bug d'order-service). Elle remonte en 500, avec sa trace complète dans les logs.
    }

    private PageRecue appelHttp(String liste) {
        PageRecue page = client.get()
                .uri(uri -> uri.path("/api/v1/produits").queryParam("ids", liste).build())
                .retrieve()
                .body(PageRecue.class);
        if (page == null || page.contenu() == null) {
            throw new IllegalStateException("Réponse vide de catalog-service");
        }
        return page;
    }
}

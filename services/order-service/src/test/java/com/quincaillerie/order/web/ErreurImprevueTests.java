package com.quincaillerie.order.web;

import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Une erreur imprévue donne un 500 propre : pas de trace technique dans la réponse,
 * mais une trace complète dans les logs, retrouvable par le correlationId.
 *
 * <p>Un contrôleur de test qui plante est ajouté au contexte. Ce contexte est donc
 * différent des autres tests (un conteneur PostgreSQL de plus, quelques secondes).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class,
        ErreurImprevueTests.ControleurQuiPlante.class})
@ExtendWith(OutputCaptureExtension.class)
class ErreurImprevueTests {

    @TestConfiguration
    @RestController
    static class ControleurQuiPlante {

        @GetMapping("/test/plantage")
        String planter() {
            throw new IllegalStateException("détail interne secret : mot de passe de la base");
        }
    }

    @Autowired
    private MockMvcTester mvc;

    @Test
    void uneErreurImprevueRepond500SansDetailTechnique(CapturedOutput sortie) {
        MvcTestResult reponse = mvc.get().uri("/test/plantage")
                .header(FiltreCorrelationId.EN_TETE, "plantage-3456")
                .exchange();

        assertThat(reponse).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(reponse).bodyJson().extractingPath("$.title").isEqualTo("Erreur interne");
        assertThat(reponse).bodyJson().extractingPath("$.correlationId").isEqualTo("plantage-3456");
        assertThat(reponse).bodyText().doesNotContain("secret").doesNotContain("IllegalStateException");
        // Le détail est dans les logs, avec le même correlationId.
        assertThat(sortie.getOut()).contains("plantage-3456").contains("IllegalStateException");
    }
}

package com.quincaillerie.order.config;

import com.quincaillerie.order.CatalogueDeTestConfiguration;
import com.quincaillerie.order.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

/** La documentation OpenAPI est publiée et décrit bien l'API des commandes. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogueDeTestConfiguration.class})
class OpenApiTests {

    @Autowired
    private MockMvcTester mvc;

    @Test
    void laDescriptionOpenApiContientLesRoutesDesCommandes() {
        MvcTestResult reponse = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(reponse).hasStatusOk();
        assertThat(reponse).bodyJson().extractingPath("$.info.title").isEqualTo("order-service");
        assertThat(reponse).bodyJson().extractingPath("$.paths").asMap()
                .containsKeys("/api/v1/commandes", "/api/v1/commandes/{id}")
                .doesNotContainKey("/actuator/health");
        assertThat(reponse).bodyJson()
                .extractingPath("$.paths['/api/v1/commandes'].post.parameters[*].name").asArray()
                .contains("Idempotency-Key", "X-Client-Id");
    }

    @Test
    void lInterfaceSwaggerEstDisponible() {
        assertThat(mvc.get().uri("/swagger-ui/index.html").exchange()).hasStatusOk();
    }
}

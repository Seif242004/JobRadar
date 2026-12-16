package com.jobradar.llmgateway.api;

import static com.jobradar.llmgateway.api.SliceSupport.service;
import static com.jobradar.llmgateway.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.llmgateway.application.ModelCatalogService;
import com.jobradar.llmgateway.config.SecurityConfig;
import com.jobradar.llmgateway.domain.Capability;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ModelsController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class ModelsControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ModelCatalogService catalog;

    @Test
    void listsProvidersModelsAndRoutes() throws Exception {
        given(catalog.catalog()).willReturn(new ModelCatalogService.Catalog(List.of(
                new ModelCatalogService.ProviderView("groq", "openai", false, "no API key configured", "CLOSED",
                        List.of(new ModelCatalogService.ModelView("llama-3.3-70b-versatile", null,
                                Set.of(Capability.CHAT), new BigDecimal("0.59"), new BigDecimal("0.79"), 131072, null,
                                false)))),
                Map.of("fast", List.of("groq/llama-3.3-70b-versatile", "mock/echo"))));

        mvc.perform(get("/v1/models").with(service()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[0].id").value("groq"))
                .andExpect(jsonPath("$.providers[0].disabledReason").value("no API key configured"))
                .andExpect(jsonPath("$.providers[0].models[0].priceIn").value(0.59))
                .andExpect(jsonPath("$.routes.fast[1]").value("mock/echo"));
    }

    @Test
    void isNotForEndUsers() throws Exception {
        mvc.perform(get("/v1/models").with(user())).andExpect(status().isForbidden());
        mvc.perform(get("/v1/models")).andExpect(status().isUnauthorized());
    }
}

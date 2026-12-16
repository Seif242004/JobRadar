package com.jobradar.llmgateway.api;

import static com.jobradar.llmgateway.api.SliceSupport.service;
import static com.jobradar.llmgateway.api.SliceSupport.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.llmgateway.application.EmbedCommand;
import com.jobradar.llmgateway.application.EmbeddingResult;
import com.jobradar.llmgateway.application.EmbeddingService;
import com.jobradar.llmgateway.config.SecurityConfig;
import com.jobradar.llmgateway.domain.Usage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(EmbeddingController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class EmbeddingControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    EmbeddingService embeddings;

    @Test
    void embedsWithDefaultProfileAndDimensions() throws Exception {
        given(embeddings.embed(any())).willReturn(new EmbeddingResult("mock", "embed", 1024,
                List.of(new float[] {0.6f, 0.8f}), Usage.tokens(2, 0), List.of(), true));

        mvc.perform(post("/v1/embeddings").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputs\":[\"java developer\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("mock"))
                .andExpect(jsonPath("$.dimensions").value(1024))
                .andExpect(jsonPath("$.vectors[0][1]").value(0.8))
                .andExpect(jsonPath("$.cached").value(true));

        ArgumentCaptor<EmbedCommand> command = ArgumentCaptor.forClass(EmbedCommand.class);
        then(embeddings).should().embed(command.capture());
        assertThat(command.getValue().profile()).isEqualTo("embedding");
        assertThat(command.getValue().dimensions()).isEqualTo(1024);
    }

    @Test
    void validatesInputsAndScope() throws Exception {
        mvc.perform(post("/v1/embeddings").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputs\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v1/embeddings").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputs\":[\"x\"],\"dimensions\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/v1/embeddings").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputs\":[\"x\"]}"))
                .andExpect(status().isForbidden());
    }
}

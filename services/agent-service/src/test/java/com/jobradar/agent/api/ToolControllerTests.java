package com.jobradar.agent.api;

import static com.jobradar.agent.api.SliceSupport.user;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.agent.application.ChatService;
import com.jobradar.agent.application.ConversationService;
import com.jobradar.agent.application.view.ToolView;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(ToolController.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
@Import(SliceSupport.AgentBeans.class)
class ToolControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ConversationService conversations;

    @MockitoBean
    ChatService chat;

    @Test
    void listsTheToolsWithTheirRiskAndSchema() throws Exception {
        given(conversations.tools()).willReturn(List.of(new ToolView("propose_application", "Puts it in the queue",
                "PROPOSE", List.of("GENERAL"), JsonMapper.builder().build().readTree("{\"type\": \"object\"}"))));

        mvc.perform(get("/tools").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("propose_application"))
                .andExpect(jsonPath("$.items[0].risk").value("PROPOSE"))
                .andExpect(jsonPath("$.items[0].parameters.type").value("object"));
    }

    @Test
    void needsAToken() throws Exception {
        mvc.perform(get("/tools")).andExpect(status().isUnauthorized());
    }
}

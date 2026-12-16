package com.jobradar.agent.application.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.ToolRisk;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class ToolRegistryTest {

    static Tool tool(String name, Set<ConversationMode> modes) {
        return new Tool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "does " + name;
            }

            @Override
            public JsonNode parameters() {
                return Schemas.parse("{\"type\": \"object\"}");
            }

            @Override
            public ToolRisk risk() {
                return ToolRisk.READ;
            }

            @Override
            public Set<ConversationMode> modes() {
                return modes;
            }

            @Override
            public ToolResult execute(JsonNode arguments, ToolContext context) {
                return ToolResult.ok(name, null);
            }
        };
    }

    @ParameterizedTest
    @ValueSource(strings = {"approve_application", "send_email", "submit_form", "confirm_bullet", "accept_suggestion"})
    void refusesToolsThatWouldActInTheUsersName(String name) {
        assertThatThrownBy(() -> new ToolRegistry(List.of(tool(name, Set.of(ConversationMode.GENERAL)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("only proposes");
    }

    @Test
    void refusesBadAndDuplicateNames() {
        assertThatThrownBy(() -> new ToolRegistry(List.of(tool("ListMatches", Set.of(ConversationMode.GENERAL)))))
                .hasMessageContaining("snake_case");
        assertThatThrownBy(() -> new ToolRegistry(List.of(tool("a", Set.of(ConversationMode.GENERAL)),
                tool("a", Set.of(ConversationMode.GENERAL))))).hasMessageContaining("two tools");
    }

    @Test
    void offersEachModeOnlyItsTools() {
        ToolRegistry registry = new ToolRegistry(List.of(
                tool("list_matches", Set.of(ConversationMode.GENERAL)),
                tool("draft_bullets", Set.of(ConversationMode.GENERAL, ConversationMode.CV_BUILDER))));

        assertThat(registry.definitionsFor(ConversationMode.CV_BUILDER)).extracting(s -> s.name())
                .containsExactly("draft_bullets");
        assertThat(registry.definitionsFor(ConversationMode.GENERAL)).extracting(s -> s.name())
                .containsExactly("draft_bullets", "list_matches");
        assertThat(registry.find("nope")).isEmpty();
        assertThat(registry.find(null)).isEmpty();
    }
}

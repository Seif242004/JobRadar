package com.jobradar.agent.api;

import com.jobradar.agent.application.ConversationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** What the copilot can do, as the model sees it, with each tool's risk level. */
@RestController
@Tag(name = "tools")
class ToolController {

    private final ConversationService conversations;

    ToolController(ConversationService conversations) {
        this.conversations = conversations;
    }

    @GetMapping("/tools")
    @Operation(summary = "The copilot's tools: name, description, risk (READ, REVERSIBLE, PROPOSE), JSON Schema")
    ToolsResponse tools() {
        return new ToolsResponse(conversations.tools());
    }
}

package com.jobradar.tailoring.api;

import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.LineRewriter;
import com.jobradar.tailoring.application.LineRewriter.Kind;
import com.jobradar.tailoring.application.LineRewriter.Line;
import com.jobradar.tailoring.application.LineRewriter.Wordings;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI wordings of one CV line, which the person asked for after being told what is sent. Nothing is
 * stored. 503 when there is no AI model or no wording kept to the facts.
 */
@RestController
class LineRewriteController {

    private final LineRewriter rewriter;

    LineRewriteController(LineRewriter rewriter) {
        this.rewriter = rewriter;
    }

    record LineRequest(@NotNull Kind kind, @NotBlank @Size(max = 800) String text, @Size(max = 200) String title) {}

    @PostMapping("/cv-line")
    @Operation(summary = "Up to three AI wordings of one CV line, with no fact added; nothing is stored")
    Wordings rewrite(CurrentUser user, @Valid @RequestBody LineRequest request) {
        return rewriter.rewrite(user.id(), new Line(request.kind(), request.text(), request.title()))
                .orElseThrow(() -> ApiException.unavailable("no-ai", "No AI wording",
                        "No AI wording kept to what the line says, or no AI model is set up."));
    }
}

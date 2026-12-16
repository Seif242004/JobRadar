package com.jobradar.application.api;

import com.jobradar.application.application.GmailLinkService;
import com.jobradar.application.application.view.GmailStatusView;
import com.jobradar.starter.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Linking the user's Gmail for sending (scope {@code gmail.send} only). The callback is a public path:
 * Google's redirect carries no JWT, and the single-use {@code state} is what identifies the user.
 */
@RestController
@RequestMapping("/applications/gmail")
@Tag(name = "Gmail", description = "Link, check and unlink the Gmail account applications are sent from")
class GmailController {

    private final GmailLinkService gmail;

    GmailController(GmailLinkService gmail) {
        this.gmail = gmail;
    }

    @GetMapping
    @Operation(summary = "Whether Gmail is linked, and which sender this instance uses")
    GmailStatusView status(CurrentUser user) {
        return gmail.status(user.id());
    }

    @GetMapping("/connect")
    @Operation(summary = "The Google consent URL (PKCE, scope gmail.send) to send the browser to")
    ConsentUrlResponse connect(CurrentUser user) {
        return new ConsentUrlResponse(gmail.connect(user.id()));
    }

    @GetMapping("/callback")
    @Operation(summary = "Google's redirect after consent (public); answers with a redirect to the web app")
    ResponseEntity<Void> callback(@RequestParam(required = false) String state,
            @RequestParam(required = false) String code, @RequestParam(required = false) String error) {
        return ResponseEntity.status(HttpStatus.FOUND).location(gmail.callback(state, code, error)).build();
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Unlink Gmail and revoke the grant at Google")
    void unlink(CurrentUser user) {
        gmail.unlink(user.id());
    }
}

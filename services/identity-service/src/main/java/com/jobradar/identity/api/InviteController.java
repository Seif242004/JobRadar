package com.jobradar.identity.api;

import com.jobradar.identity.api.dto.CreateInviteRequest;
import com.jobradar.identity.api.dto.CreatedInviteResponse;
import com.jobradar.identity.api.dto.InviteResponse;
import com.jobradar.identity.application.InviteService;
import com.jobradar.identity.domain.Invite;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.CursorPage;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Invite management, administrators only. */
@RestController
@RequestMapping("/invites")
@PreAuthorize("hasRole('ADMIN')")
public class InviteController {

    private final InviteService invites;

    public InviteController(InviteService invites) {
        this.invites = invites;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedInviteResponse create(CurrentUser admin, @Valid @RequestBody(required = false) CreateInviteRequest request) {
        String email = request == null ? null : request.email();
        Duration ttl = request == null || request.expiresInDays() == null ? null : Duration.ofDays(request.expiresInDays());
        return CreatedInviteResponse.from(invites.create(admin.id(), email, ttl));
    }

    /** Revokes an unused invite; 409 when someone already signed up with it. */
    @DeleteMapping("/{code}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable String code) {
        invites.revoke(code);
    }

    @GetMapping
    public CursorPage<InviteResponse> list(@RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        CursorPage<Invite> page = invites.list(cursor, limit);
        Instant now = invites.now();
        return CursorPage.of(page.items().stream().map(i -> InviteResponse.from(i, now)).toList(), page.nextCursor());
    }
}

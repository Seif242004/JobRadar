package com.jobradar.identity.application;

import com.jobradar.identity.application.port.InviteRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.Invite;
import com.jobradar.identity.domain.InviteCode;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Administrators hand out invite codes; see {@link Invite}. */
@Service
public class InviteService {

    static final Duration MAX_TTL = Duration.ofDays(90);
    private static final int MAX_CODE_ATTEMPTS = 5;

    private final InviteRepository invites;
    private final Clock clock;
    private final Duration defaultTtl;
    private final SecureRandom random = new SecureRandom();

    public InviteService(InviteRepository invites, Clock clock, IdentityProperties properties) {
        this.invites = invites;
        this.clock = clock;
        this.defaultTtl = properties.inviteTtl();
    }

    /**
     * @param email optional: bind the invite to one address
     * @param ttl   optional: validity, at most 90 days; defaults to {@code jobradar.identity.invite-ttl}
     */
    @Transactional
    public Invite create(UUID adminId, String email, Duration ttl) {
        Duration validity = ttl == null ? defaultTtl : ttl;
        if (validity.isNegative() || validity.isZero() || validity.compareTo(MAX_TTL) > 0) {
            throw ApiException.badRequest("invalid-invite-ttl", "Invalid invite validity",
                    "An invite must be valid for between one minute and 90 days.");
        }
        Instant now = clock.instant();
        return invites.save(Invite.issue(uniqueCode(), adminId, email, now, now.plus(validity)));
    }

    /**
     * Withdraws an invite nobody has used yet, so the code stops working. A used invite stays: it records
     * who brought the account in.
     */
    @Transactional
    public void revoke(String rawCode) {
        Invite invite = invites.findByCodeForUpdate(InviteCode.normalize(rawCode))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "invite-not-found", "Invite not found",
                        "There is no invite with this code."));
        if (invite.usedAt() != null) {
            throw ApiException.conflict("invite-used", "Invite already used",
                    "Someone already signed up with this invite, so it cannot be revoked.");
        }
        invites.delete(invite);
    }

    @Transactional(readOnly = true)
    public CursorPage<Invite> list(String cursor, Integer requestedLimit) {
        int limit = CursorPage.limit(requestedLimit);
        Instant afterCreatedAt = null;
        String afterCode = null;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = CursorPage.decode(cursor).split("\\|", 2);
            try {
                afterCreatedAt = Instant.parse(parts[0]);
                afterCode = parts[1];
            } catch (DateTimeParseException | ArrayIndexOutOfBoundsException e) {
                throw ApiException.badRequest("invalid-cursor", "Invalid cursor", "the cursor is not one this API issued");
            }
        }
        // Fetch one extra row to know whether another page exists.
        List<Invite> rows = invites.findPage(afterCreatedAt, afterCode, limit + 1);
        if (rows.size() <= limit) {
            return CursorPage.of(rows, null);
        }
        List<Invite> page = rows.subList(0, limit);
        Invite last = page.getLast();
        return CursorPage.of(page, CursorPage.encode(last.createdAt() + "|" + last.code()));
    }

    public Instant now() {
        return clock.instant();
    }

    private String uniqueCode() {
        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = InviteCode.generate(random);
            if (!invites.existsByCode(code)) {
                return code;
            }
        }
        // With ~79 bits per code this is practically unreachable; fail loudly rather than loop.
        throw new IllegalStateException("could not generate a unique invite code");
    }
}

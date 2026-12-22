package com.jobradar.identity.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.identity.application.port.UserRepository;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.EmailAddress;
import com.jobradar.identity.domain.PasswordPolicy;
import com.jobradar.identity.domain.Role;
import com.jobradar.identity.domain.WeakPasswordException;
import java.time.Clock;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Solves the invite-only chicken-and-egg problem. On an empty database, and only when
 * {@code JOBRADAR_ADMIN_EMAIL} and {@code JOBRADAR_ADMIN_PASSWORD} are set, the first administrator is
 * created, who can then hand out invites. On a database that already has users, an existing account
 * whose address is {@code JOBRADAR_ADMIN_EMAIL} is made an administrator (the password is not needed
 * and is never changed). Running again does nothing, so the variables can stay set.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final IdentityProperties.BootstrapAdmin admin;
    private final Clock clock;

    public AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder, ApplicationEventPublisher events,
            IdentityProperties properties, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.admin = properties.bootstrapAdmin();
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!admin.hasEmail()) {
            return;
        }
        if (users.count() > 0) {
            promoteExistingAccount();
            return;
        }
        if (!admin.configured()) {
            return;
        }
        String email = EmailAddress.normalize(admin.email());
        try {
            PasswordPolicy.check(admin.password(), email);
        } catch (WeakPasswordException e) {
            // Fail fast: silently skipping would leave an invite-only system nobody can enter.
            throw new IllegalStateException("JOBRADAR_ADMIN_PASSWORD is too weak: " + String.join("; ", e.violations()), e);
        }
        AppUser user = users.save(AppUser.register(UuidV7.next(clock), email, passwordEncoder.encode(admin.password()),
                admin.displayName(), Set.of(Role.USER, Role.ADMIN), clock.instant()));
        events.publishEvent(new UserRegistered(user.id(), user.email(), user.displayName()));
        log.info("bootstrap administrator created id={} email={}", user.id(), EmailAddress.mask(email));
    }

    private void promoteExistingAccount() {
        String email = EmailAddress.normalize(admin.email());
        users.findByEmail(email).filter(AppUser::isActive).filter(u -> !u.isAdmin()).ifPresent(user -> {
            user.grantAdmin();
            users.save(user);
            log.info("made existing account an administrator id={} email={}", user.id(), EmailAddress.mask(email));
        });
    }
}

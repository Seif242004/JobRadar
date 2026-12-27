package com.jobradar.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.UserRegistered;
import com.jobradar.identity.config.IdentityConfig;
import com.jobradar.identity.config.IdentityProperties;
import com.jobradar.identity.domain.AppUser;
import com.jobradar.identity.domain.Invite;
import com.jobradar.identity.domain.InviteNotRedeemableException;
import com.jobradar.identity.domain.RefreshToken;
import com.jobradar.identity.domain.Role;
import com.jobradar.identity.domain.TokenHash;
import com.jobradar.identity.domain.WeakPasswordException;
import com.jobradar.identity.support.InMemoryInviteRepository;
import com.jobradar.identity.support.InMemoryRefreshTokenRepository;
import com.jobradar.identity.support.InMemoryUserRepository;
import com.jobradar.identity.support.TestIdentity;
import com.jobradar.starter.web.ApiException;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class AuthServiceTest {

    private static final String PASSWORD = "correct horse battery";
    private static final String CODE = "ABCD-EFGH-JKMN-PQRS";

    private static final PlatformTransactionManager NO_TRANSACTIONS = new PlatformTransactionManager() {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {}

        @Override
        public void rollback(TransactionStatus status) {}
    };

    /** Runs each block as it is; IdentityFlowIT covers the real transactions. */
    private static final TransactionTemplate TX = new TransactionTemplate(NO_TRANSACTIONS);

    private final TestIdentity identity = TestIdentity.create();
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final InMemoryInviteRepository invites = new InMemoryInviteRepository();
    private final InMemoryRefreshTokenRepository refreshTokens = new InMemoryRefreshTokenRepository();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final List<Object> events = new ArrayList<>();
    private AuthService auth;

    @BeforeEach
    void setUp() {
        auth = service(false);
        invites.save(Invite.issue(CODE, UUID.randomUUID(), null, identity.clock.instant(),
                identity.clock.instant().plus(Duration.ofDays(7))));
    }

    private AuthService service(boolean openRegistration) {
        var properties = TestIdentity.properties(openRegistration);
        return new AuthService(users, invites, refreshTokens, encoder, identity.issuer,
                new LoginAttemptGuard(properties, identity.clock), events::add, identity.clock,
                TX, properties);
    }

    private TokenPair register(String email) {
        return auth.register(new RegisterCommand(CODE, email, PASSWORD, "Seif"));
    }

    @Nested
    class Registration {

        @Test
        void createsAUserRedeemsTheInvitePublishesTheEventAndLogsIn() throws Exception {
            TokenPair tokens = register("Seif@Example.com");

            AppUser user = users.findByEmail("seif@example.com").orElseThrow();
            assertThat(user.roles()).containsExactly(Role.USER);
            assertThat(encoder.matches(PASSWORD, user.passwordHash())).isTrue();
            assertThat(invites.findByCodeForUpdate(CODE).orElseThrow().usedBy()).isEqualTo(user.id());
            assertThat(events).containsExactly(new UserRegistered(user.id(), "seif@example.com", "Seif"));
            assertThat(SignedJWT.parse(tokens.accessToken()).getJWTClaimsSet().getSubject())
                    .isEqualTo(user.id().toString());
            assertThat(tokens.expiresInSeconds()).isEqualTo(900);
        }

        @Test
        void acceptsTheCodeInAnyCaseAndSpacing() {
            auth.register(new RegisterCommand("abcd efgh jkmn pqrs", "a@example.com", PASSWORD, "A"));
            assertThat(users.count()).isOne();
        }

        @Test
        void requiresAnInviteUnlessRegistrationIsOpen() {
            assertThatThrownBy(() -> auth.register(new RegisterCommand(null, "a@example.com", PASSWORD, "A")))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invite-required"));

            service(true).register(new RegisterCommand(null, "a@example.com", PASSWORD, "A"));
            assertThat(users.count()).isOne();
        }

        @Test
        void acceptsASharedCodeFromTheConfigurationAnyNumberOfTimes() {
            var base = TestIdentity.properties(false);
            var properties = new IdentityProperties(false, base.accessTokenTtl(), base.refreshTokenTtl(),
                    base.serviceTokenTtl(), base.inviteTtl(), base.passwordHashStrength(), base.keys(),
                    base.loginThrottle(), base.bootstrapAdmin(), base.serviceClients(), base.deletionReplay(),
                    List.of(" Recruiters-2027 ", ""));
            AuthService shared = new AuthService(users, invites, refreshTokens, encoder, identity.issuer,
                    new LoginAttemptGuard(properties, identity.clock), events::add, identity.clock,
                TX, properties);

            shared.register(new RegisterCommand("recruiters-2027", "a@example.com", PASSWORD, "A"));
            shared.register(new RegisterCommand("RECRUITERS-2027", "b@example.com", PASSWORD, "B"));

            assertThat(users.count()).isEqualTo(2);
            // The one-time invite is untouched, and a wrong shared code is still an unknown invite.
            assertThat(invites.findByCodeForUpdate(CODE).orElseThrow().usedAt()).isNull();
            assertThatThrownBy(() -> shared.register(new RegisterCommand("recruiters-2028", "c@example.com",
                    PASSWORD, "C"))).isInstanceOf(InviteNotRedeemableException.class);
        }

        @Test
        void rejectsAnUnknownOrUsedCode() {
            assertThatThrownBy(() -> auth.register(new RegisterCommand("ZZZZ-ZZZZ-ZZZZ-ZZZZ", "a@example.com", PASSWORD, "A")))
                    .isInstanceOfSatisfying(InviteNotRedeemableException.class,
                            e -> assertThat(e.reason()).isEqualTo(InviteNotRedeemableException.Reason.UNKNOWN));
            register("first@example.com");
            assertThatThrownBy(() -> register("second@example.com"))
                    .isInstanceOfSatisfying(InviteNotRedeemableException.class,
                            e -> assertThat(e.reason()).isEqualTo(InviteNotRedeemableException.Reason.ALREADY_USED));
        }

        @Test
        void rejectsATakenEmailRegardlessOfCase() {
            service(true).register(new RegisterCommand(null, "seif@example.com", PASSWORD, "A"));
            assertThatThrownBy(() -> register("SEIF@example.com"))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.type().toString()).endsWith("/email-taken"));
        }

        @Test
        void enforcesThePasswordPolicyBeforeAnythingElse() {
            assertThatThrownBy(() -> auth.register(new RegisterCommand(CODE, "a@example.com", "short", "A")))
                    .isInstanceOf(WeakPasswordException.class);
            assertThat(invites.findByCodeForUpdate(CODE).orElseThrow().usedAt()).isNull();
        }
    }

    @Nested
    class Login {

        @BeforeEach
        void registered() {
            register("seif@example.com");
            events.clear();
        }

        @Test
        void issuesANewSessionAndRecordsTheLogin() {
            TokenPair tokens = auth.login("SEIF@example.com", PASSWORD, "10.0.0.1");
            assertThat(tokens.refreshToken()).hasSizeGreaterThanOrEqualTo(43);
            assertThat(users.findByEmail("seif@example.com").orElseThrow().lastLoginAt())
                    .isEqualTo(identity.clock.instant());
            // Registration and login are two separate sessions (two families).
            assertThat(refreshTokens.all()).extracting(RefreshToken::familyId).doesNotHaveDuplicates();
        }

        @Test
        void movesAnAccountToTodaysHashingCostOnceItsPasswordWasChecked() {
            AppUser user = users.findByEmail("seif@example.com").orElseThrow();
            String slower = new BCryptPasswordEncoder(6).encode(PASSWORD);
            user.changePassword(slower);
            var properties = TestIdentity.properties(false);
            var today = new AuthService(users, invites, refreshTokens, IdentityConfig.passwordEncoder(4), identity.issuer,
                    new LoginAttemptGuard(properties, identity.clock), events::add, identity.clock, TX, properties);

            assertThatThrownBy(() -> today.login("seif@example.com", "wrong password!", "10.0.0.1"));
            assertThat(user.passwordHash()).isEqualTo(slower);

            today.login("seif@example.com", PASSWORD, "10.0.0.1");
            String moved = users.findByEmail("seif@example.com").orElseThrow().passwordHash();
            assertThat(moved).startsWith("$2a$04$");
            assertThat(encoder.matches(PASSWORD, moved)).isTrue();

            today.login("seif@example.com", PASSWORD, "10.0.0.1");
            assertThat(users.findByEmail("seif@example.com").orElseThrow().passwordHash()).isEqualTo(moved);
        }

        @Test
        void storesOnlyTheHashOfTheRefreshToken() {
            TokenPair tokens = auth.login("seif@example.com", PASSWORD, "10.0.0.1");
            assertThat(refreshTokens.all()).extracting(RefreshToken::tokenHash)
                    .contains(TokenHash.sha256(tokens.refreshToken()))
                    .doesNotContain(tokens.refreshToken());
        }

        @Test
        void aWrongPasswordAndAnUnknownEmailFailTheSameWay() {
            assertThatThrownBy(() -> auth.login("seif@example.com", "wrong password!", "10.0.0.1"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-credentials"));
            assertThatThrownBy(() -> auth.login("nobody@example.com", PASSWORD, "10.0.0.1"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-credentials"));
        }

        @Test
        void locksTheAccountAfterRepeatedFailuresEvenForTheRightPassword() {
            for (int i = 0; i < 3; i++) {
                assertThatThrownBy(() -> auth.login("seif@example.com", "wrong password!", "10.0.0.1"))
                        .isNotInstanceOf(LoginThrottledException.class);
            }
            assertThatThrownBy(() -> auth.login("seif@example.com", PASSWORD, "10.0.0.1"))
                    .isInstanceOf(LoginThrottledException.class);
            identity.clock.advance(Duration.ofMinutes(15));
            auth.login("seif@example.com", PASSWORD, "10.0.0.1");
        }

        @Test
        void overlongPasswordsSimplyFail() {
            assertThatThrownBy(() -> auth.login("seif@example.com", "x".repeat(100), "10.0.0.1"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-credentials"));
        }

        @Test
        void aDeletedAccountCannotLogIn() {
            users.findByEmail("seif@example.com").orElseThrow().delete(identity.clock.instant());
            assertThatThrownBy(() -> auth.login("seif@example.com", PASSWORD, "10.0.0.1"))
                    .isInstanceOf(ApiException.class);
        }
    }

    @Nested
    class Refresh {

        private TokenPair session;

        @BeforeEach
        void loggedIn() {
            session = register("seif@example.com");
        }

        @Test
        void rotatesTheRefreshTokenWithinTheSameFamily() {
            identity.clock.advance(Duration.ofMinutes(20));
            TokenPair next = auth.refresh(session.refreshToken());

            assertThat(next.refreshToken()).isNotEqualTo(session.refreshToken());
            assertThat(next.accessToken()).isNotEqualTo(session.accessToken());
            RefreshToken old = refreshTokens.findByTokenHash(TokenHash.sha256(session.refreshToken())).orElseThrow();
            RefreshToken successor = refreshTokens.findByTokenHash(TokenHash.sha256(next.refreshToken())).orElseThrow();
            assertThat(old.replacedBy()).isEqualTo(successor.id());
            assertThat(successor.familyId()).isEqualTo(old.familyId());
            assertThat(successor.expiresAt()).isEqualTo(identity.clock.instant().plus(Duration.ofDays(30)));
        }

        @Test
        void reusingARotatedTokenRevokesTheWholeFamily() {
            TokenPair second = auth.refresh(session.refreshToken());
            TokenPair third = auth.refresh(second.refreshToken());

            // An attacker replays the first token after the legitimate client moved on.
            assertThatThrownBy(() -> auth.refresh(session.refreshToken()))
                    .isInstanceOfSatisfying(IdentityProblems.RefreshTokenReusedException.class, e -> {
                        assertThat(e.status().value()).isEqualTo(401);
                        assertThat(e.type().toString()).endsWith("/refresh-token-reused");
                    });

            UUID family = refreshTokens.findByTokenHash(TokenHash.sha256(third.refreshToken())).orElseThrow().familyId();
            assertThat(refreshTokens.family(family)).allSatisfy(t -> assertThat(t.isRevoked()).isTrue());
            // The legitimate client's current token is dead too: the session is over for everyone.
            assertThatThrownBy(() -> auth.refresh(third.refreshToken()))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-refresh-token"));
        }

        @Test
        void reuseInOneSessionLeavesOtherSessionsAlone() {
            TokenPair otherDevice = auth.login("seif@example.com", PASSWORD, "10.0.0.2");
            auth.refresh(session.refreshToken());
            assertThatThrownBy(() -> auth.refresh(session.refreshToken()))
                    .isInstanceOf(IdentityProblems.RefreshTokenReusedException.class);

            assertThat(auth.refresh(otherDevice.refreshToken()).accessToken()).isNotBlank();
        }

        @Test
        void expiredOrUnknownTokensAreRejected() {
            assertThatThrownBy(() -> auth.refresh("not-a-token"))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-refresh-token"));
            identity.clock.advance(Duration.ofDays(30));
            assertThatThrownBy(() -> auth.refresh(session.refreshToken()))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-refresh-token"));
        }

        @Test
        void logoutRevokesTheFamilyAndIsIdempotent() {
            TokenPair next = auth.refresh(session.refreshToken());
            auth.logout(next.refreshToken());
            auth.logout(next.refreshToken());
            auth.logout("unknown-token");

            assertThatThrownBy(() -> auth.refresh(next.refreshToken()))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/invalid-refresh-token"));
        }

        @Test
        void aDeletedUsersTokensStopWorking() {
            users.findByEmail("seif@example.com").orElseThrow().delete(identity.clock.instant());
            assertThatThrownBy(() -> auth.refresh(session.refreshToken())).isInstanceOf(ApiException.class);
        }
    }

    @Nested
    class ChangePassword {

        private static final String NEW_PASSWORD = "a brand new passphrase";

        private TokenPair firstSession;
        private UUID userId;

        @BeforeEach
        void registered() {
            firstSession = register("seif@example.com");
            userId = users.findByEmail("seif@example.com").orElseThrow().id();
        }

        @Test
        void changesThePasswordSignsOutOtherSessionsAndStartsAFreshOne() {
            TokenPair otherDevice = auth.login("seif@example.com", PASSWORD, "10.0.0.2");

            TokenPair fresh = auth.changePassword(userId, PASSWORD, NEW_PASSWORD);

            assertThat(encoder.matches(NEW_PASSWORD, users.findById(userId).orElseThrow().passwordHash())).isTrue();
            assertThatThrownBy(() -> auth.refresh(firstSession.refreshToken())).isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> auth.refresh(otherDevice.refreshToken())).isInstanceOf(ApiException.class);
            auth.refresh(fresh.refreshToken());
            auth.login("seif@example.com", NEW_PASSWORD, "10.0.0.1");
            assertThatThrownBy(() -> auth.login("seif@example.com", PASSWORD, "10.0.0.1"))
                    .isInstanceOf(ApiException.class);
        }

        @Test
        void signingOutTheOthersKeepsThisDeviceAndThePassword() {
            TokenPair otherDevice = auth.login("seif@example.com", PASSWORD, "10.0.0.2");

            TokenPair fresh = auth.signOutOthers(userId);

            assertThatThrownBy(() -> auth.refresh(firstSession.refreshToken())).isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> auth.refresh(otherDevice.refreshToken())).isInstanceOf(ApiException.class);
            auth.refresh(fresh.refreshToken());
            auth.login("seif@example.com", PASSWORD, "10.0.0.1");
        }

        @Test
        void aWrongCurrentPasswordChangesNothing() {
            assertThatThrownBy(() -> auth.changePassword(userId, "not my password", NEW_PASSWORD))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/wrong-password"));
            assertThat(encoder.matches(PASSWORD, users.findById(userId).orElseThrow().passwordHash())).isTrue();
            auth.refresh(firstSession.refreshToken());
        }

        @Test
        void repeatedWrongGuessesAreThrottledLikeLogin() {
            for (int i = 0; i < 3; i++) {
                assertThatThrownBy(() -> auth.changePassword(userId, "not my password", NEW_PASSWORD))
                        .isNotInstanceOf(LoginThrottledException.class);
            }
            assertThatThrownBy(() -> auth.changePassword(userId, PASSWORD, NEW_PASSWORD))
                    .isInstanceOf(LoginThrottledException.class);
        }

        @Test
        void theNewPasswordMustMeetThePolicy() {
            assertThatThrownBy(() -> auth.changePassword(userId, PASSWORD, "short"))
                    .isInstanceOf(WeakPasswordException.class);
            assertThat(encoder.matches(PASSWORD, users.findById(userId).orElseThrow().passwordHash())).isTrue();
        }

        @Test
        void aDeletedAccountCannotChangeItsPassword() {
            users.findById(userId).orElseThrow().delete(identity.clock.instant());
            assertThatThrownBy(() -> auth.changePassword(userId, PASSWORD, NEW_PASSWORD))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.type().toString()).endsWith("/account-not-found"));
        }
    }

    @Test
    void anAdministratorsTokenCarriesTheAdminRole() throws Exception {
        AppUser admin = users.save(AppUser.register(UUID.randomUUID(), "admin@example.com", encoder.encode(PASSWORD),
                "Admin", Set.of(Role.ADMIN), identity.clock.instant()));
        TokenPair tokens = auth.login(admin.email(), PASSWORD, null);
        assertThat(SignedJWT.parse(tokens.accessToken()).getJWTClaimsSet().getStringListClaim("roles"))
                .containsExactly("USER", "ADMIN");
    }
}

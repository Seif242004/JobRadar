package com.jobradar.application.application;

import com.jobradar.application.application.port.CvDocuments;
import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.port.GoogleAuthorization;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.PostingCatalog;
import com.jobradar.application.application.port.ProfileDirectory;
import com.jobradar.application.application.port.TokenCipher;
import com.jobradar.application.domain.GhostPolicy;
import com.jobradar.application.domain.OutgoingEmail;
import com.jobradar.application.domain.PostingFacts;
import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.starter.events.IdempotentConsumer;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The whole application layer wired with in-memory adapters and fakes for every other service, the
 * way Spring wires it in production. Tests arrange the world, call a use case and look at the stores.
 */
final class World {

    static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");   // 12:00 in Cairo (UTC+2 in December)
    static final UUID USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000001");
    static final UUID OTHER_USER = UUID.fromString("0193e0a0-0000-7000-8000-000000000002");

    final MutableClock clock = new MutableClock(NOW);
    final ApplicationSettings settings = ApplicationSettings.defaults();
    final GhostPolicy ghostPolicy = new GhostPolicy(settings.ghostAfter());

    final InMemoryStores.Applications applications = new InMemoryStores.Applications();
    final InMemoryStores.History history = new InMemoryStores.History();
    final InMemoryStores.FollowUps followUps = new InMemoryStores.FollowUps();
    final InMemoryStores.Ledger ledger = new InMemoryStores.Ledger();
    final InMemoryStores.CvVersions cvVersions = new InMemoryStores.CvVersions();
    final InMemoryStores.GmailLinks gmailLinks = new InMemoryStores.GmailLinks();
    final InMemoryStores.OAuthStates oauthStates = new InMemoryStores.OAuthStates();
    final InMemoryStores.IdempotencyKeys idempotencyKeys = new InMemoryStores.IdempotencyKeys();

    final List<Object> events = new ArrayList<>();
    final Profiles profiles = new Profiles();
    final Postings postings = new Postings();
    final Cvs cvs = new Cvs();
    final RecordingMailer mailer = new RecordingMailer();
    final FakeGoogle google = new FakeGoogle();
    final FakeCipher cipher = new FakeCipher();
    final ProcessedEvents processed = new ProcessedEvents();

    final ApplicationEvents applicationEvents = new ApplicationEvents(events::add);
    final Transitions transitions = new Transitions(applications, history, followUps, applicationEvents, settings, clock);
    final ApprovalSteps steps = new ApprovalSteps(applications, userId -> { }, transitions, clock);
    final SendService sends = new SendService(applications, ledger, cvs, mailer, steps, clock);
    final ApprovalService approvals = new ApprovalService(applications, steps, sends, ledger, mailer, profiles,
            settings, clock);
    final ProposalService proposals = new ProposalService(applications, history, cvVersions, postings, profiles,
            applicationEvents, processed, clock);
    final StatusService statuses = new StatusService(applications, history, ledger, transitions, ghostPolicy, clock);
    final ManualApplyService manualApply = new ManualApplyService(applications, history, cvVersions, postings, ledger,
            transitions, statuses, clock);
    final ApplicationQueryService queries = new ApplicationQueryService(applications, history, followUps, ledger,
            ghostPolicy, clock);
    final StatsService stats = new StatsService(applications, history, profiles, settings, clock);
    final FollowUpService followUpService = new FollowUpService(followUps, applications, settings, clock);
    final IdempotencyService idempotency = new IdempotencyService(idempotencyKeys, settings, clock);
    final GmailLinkService gmail = new GmailLinkService(gmailLinks, oauthStates, google, cipher, mailer, settings,
            clock);
    final ErasureService erasure = new ErasureService(applications, history, followUps, ledger, gmailLinks,
            oauthStates, cvVersions, idempotencyKeys, gmail, processed);
    final MaintenanceService maintenance = new MaintenanceService(followUpService,
            new InterviewReminder(applications, applicationEvents, clock), ledger, applications, steps,
            idempotency, oauthStates, settings, clock);

    World() {
        applications.ledger = ledger;
        profiles.put(USER, new ProfileDirectory.ProfileFacts("Seif Tamer", "seif@example.com", 10, "Africa/Cairo"));
    }

    /** A posting that takes applications by email, with a CV tailored for it. */
    UUID emailPosting(String title) {
        UUID postingId = UUID.randomUUID();
        postings.put(new PostingFacts(postingId, title, "Acme", "wuzzuf", ApplyChannel.EMAIL,
                "https://acme.example/jobs/1", "jobs@acme.example", null));
        cvVersions.record(UUID.randomUUID(), USER, postingId, 0.9, clock.instant());
        return postingId;
    }

    UUID webPosting(String title) {
        UUID postingId = UUID.randomUUID();
        postings.put(new PostingFacts(postingId, title, "Globex", "greenhouse", ApplyChannel.ATS,
                "https://boards.greenhouse.io/globex/jobs/2", null, null));
        return postingId;
    }

    UUID propose(UUID postingId) {
        return proposals.propose(USER, new ProposalCommand(postingId, null, null, null),
                com.jobradar.application.domain.ProposedBy.USER).id();
    }

    void linkGmail() {
        gmailLinks.save(new com.jobradar.application.domain.GmailLink(USER, cipher.encrypt("refresh", USER),
                GoogleAuthorization.GMAIL_SEND_SCOPE, clock.instant()));
    }

    <T> List<T> events(Class<T> type) {
        return events.stream().filter(type::isInstance).map(type::cast).toList();
    }

    static final class Profiles implements ProfileDirectory {
        final Map<UUID, ProfileFacts> rows = new HashMap<>();
        boolean down;

        void put(UUID userId, ProfileFacts facts) {
            rows.put(userId, facts);
        }

        @Override
        public Optional<ProfileFacts> find(UUID userId) {
            if (down) {
                throw new DownstreamException("profile-service", "down", null);
            }
            return Optional.ofNullable(rows.get(userId));
        }
    }

    static final class Postings implements PostingCatalog {
        final Map<UUID, PostingFacts> rows = new HashMap<>();
        boolean down;

        void put(PostingFacts posting) {
            rows.put(posting.postingId(), posting);
        }

        @Override
        public Optional<PostingFacts> find(UUID postingId) {
            if (down) {
                throw new DownstreamException("ingestion-service", "down", null);
            }
            return Optional.ofNullable(rows.get(postingId));
        }
    }

    static final class Cvs implements CvDocuments {
        boolean down;

        @Override
        public byte[] pdf(UUID cvVersionId) {
            if (down) {
                throw new DownstreamException("tailoring-service", "down", null);
            }
            return ("%PDF-1.7 cv " + cvVersionId).getBytes();
        }
    }

    /** Records what would have been sent; can be told to fail the next sends in a given way. */
    static final class RecordingMailer implements MailSender {
        final List<OutgoingEmail> sent = new ArrayList<>();
        Readiness readiness = Readiness.READY;
        MailDeliveryException.Kind failWith;

        @Override
        public String name() {
            return "gmail";
        }

        @Override
        public Readiness readiness(UUID userId) {
            return readiness;
        }

        @Override
        public String send(UUID userId, OutgoingEmail email) {
            if (failWith != null) {
                throw new MailDeliveryException(failWith, "simulated " + failWith);
            }
            sent.add(email);
            return "gmail-" + sent.size();
        }
    }

    static final class FakeGoogle implements GoogleAuthorization {
        boolean configured = true;
        Grant grant = new Grant("refresh-token-1", GMAIL_SEND_SCOPE);
        RuntimeException exchangeFailure;
        final List<String[]> exchanges = new ArrayList<>();
        final List<String> revoked = new ArrayList<>();

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public URI consentUrl(String state, String codeChallenge) {
            return URI.create("https://accounts.example/auth?state=" + state + "&code_challenge=" + codeChallenge);
        }

        @Override
        public Grant exchange(String code, String codeVerifier) {
            exchanges.add(new String[] {code, codeVerifier});
            if (exchangeFailure != null) {
                throw exchangeFailure;
            }
            return grant;
        }

        @Override
        public void revoke(String refreshToken) {
            revoked.add(refreshToken);
        }
    }

    /** Not encryption, just owner binding, which is what the services rely on. */
    static final class FakeCipher implements TokenCipher {
        boolean configured = true;

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public String encrypt(String plaintext, UUID owner) {
            return "enc:" + owner + ":" + plaintext;
        }

        @Override
        public String decrypt(String ciphertext, UUID owner) {
            String prefix = "enc:" + owner + ":";
            if (!ciphertext.startsWith(prefix)) {
                throw new IllegalStateException("wrong owner");
            }
            return ciphertext.substring(prefix.length());
        }
    }

    static final class ProcessedEvents extends IdempotentConsumer {
        final Set<UUID> seen = new HashSet<>();

        ProcessedEvents() {
            super(null);
        }

        @Override
        public boolean firstDelivery(UUID eventId) {
            return seen.add(eventId);
        }
    }
}

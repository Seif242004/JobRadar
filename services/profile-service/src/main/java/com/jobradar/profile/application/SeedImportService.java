package com.jobradar.profile.application;

import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.imports.ProfileSeed;
import com.jobradar.profile.application.imports.SeedTranslator;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.port.CvHeaderRepository;
import com.jobradar.profile.application.port.ImportLedger;
import com.jobradar.profile.application.port.PreferencesRepository;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.profile.domain.CvHeader;
import com.jobradar.profile.domain.HeaderValues;
import com.jobradar.profile.domain.PreferenceValues;
import com.jobradar.profile.domain.Preferences;
import com.jobradar.starter.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Imports a v1 seed file. Idempotent twice over: the same content (by SHA-256 of its canonical JSON)
 * is applied once, and a bullet the user already has (same section and text) is never duplicated, so
 * bullet IDs referenced by tailored CVs stay stable across re-imports.
 */
@Service
public class SeedImportService {

    static final String LEDGER_KIND = "seed";
    /** Far above any real CV; a file past these is refused before anything is written. */
    static final int MAX_ENTRIES = 200;
    static final int MAX_BULLETS = 1_000;
    static final int MAX_LIST_ITEMS = 100;

    private final SeedTranslator translator = new SeedTranslator();
    private final ImportLedger ledger;
    private final CvHeaderRepository headers;
    private final PreferencesRepository preferences;
    private final BulletRepository bullets;
    private final BulletService bulletService;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final JsonMapper json;
    private final Clock clock;

    public SeedImportService(ImportLedger ledger, CvHeaderRepository headers, PreferencesRepository preferences,
            BulletRepository bullets, BulletService bulletService, ProfileProvisioningService provisioning,
            ProfileChanges changes, JsonMapper json, Clock clock) {
        this.ledger = ledger;
        this.headers = headers;
        this.preferences = preferences;
        this.bullets = bullets;
        this.bulletService = bulletService;
        this.provisioning = provisioning;
        this.changes = changes;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param applied false when this exact content had been imported before (nothing changed)
     */
    public record Result(boolean applied, int bulletsCreated, int draftsCreated, int bulletsSkipped,
            boolean headerUpdated, boolean preferencesUpdated) {}

    @Transactional
    public Result importSeed(UUID userId, ProfileSeed seed) {
        checkSize(seed);
        provisioning.ensureProfile(userId);
        if (!ledger.recordIfNew(userId, LEDGER_KIND, contentHash(seed), clock.instant())) {
            return new Result(false, 0, 0, 0, false, false);
        }
        Set<ProfileSection> sections = EnumSet.noneOf(ProfileSection.class);

        CvHeader header = headers.findById(userId).orElseThrow();
        HeaderValues merged = seedWins(translator.header(seed), header.values());
        boolean headerUpdated = !merged.equals(header.values());
        if (headerUpdated) {
            header.replace(merged, clock.instant());
            sections.add(ProfileSection.HEADER);
        }

        // As in v1: once the user has finished onboarding, their own search preferences win over the file.
        Preferences prefs = preferences.findById(userId).orElseThrow();
        boolean preferencesUpdated = false;
        if (prefs.onboardingCompletedAt() == null) {
            LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(prefs.values().timezone())));
            PreferenceValues next = translator.preferences(seed, prefs.values(), today);
            if (!next.equals(prefs.values())) {
                prefs.apply(next, clock.instant());
                preferencesUpdated = true;
                sections.add(ProfileSection.PREFERENCES);
            }
        }

        int created = 0;
        int drafts = 0;
        int skipped = 0;
        for (SeedTranslator.SeedBullet bullet : translator.bullets(seed)) {
            if (bullets.existsByUserIdAndSectionAndText(userId, bullet.content().section(), bullet.content().text())) {
                skipped++;
                continue;
            }
            bulletService.add(userId, bullet.content(), bullet.draft() ? BulletStatus.DRAFT : BulletStatus.ACTIVE,
                    BulletSource.SEED_IMPORT);
            if (bullet.draft()) {
                drafts++;
            } else {
                created++;
            }
        }
        if (created > 0) {
            sections.add(ProfileSection.BULLETS);
        }
        changes.record(userId, sections);
        return new Result(true, created, drafts, skipped, headerUpdated, preferencesUpdated);
    }

    /** SHA-256 of the canonical JSON (records serialise in declaration order), so whitespace is irrelevant. */
    String contentHash(ProfileSeed seed) {
        try {
            byte[] canonical = json.writeValueAsString(seed).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    /** The seed is the source of truth for what it contains; fields it leaves out keep their value. */
    private static HeaderValues seedWins(HeaderValues seed, HeaderValues current) {
        return new HeaderValues(
                seed.fullName() != null ? seed.fullName() : current.fullName(),
                seed.headline() != null ? seed.headline() : current.headline(),
                seed.email() != null ? seed.email() : current.email(),
                seed.phone() != null ? seed.phone() : current.phone(),
                seed.location() != null ? seed.location() : current.location(),
                seed.links().isEmpty() ? current.links() : seed.links(),
                seed.education().isEmpty() ? current.education() : seed.education(),
                seed.languages().isEmpty() ? current.languages() : seed.languages(),
                seed.groups().isEmpty() ? current.groups() : List.copyOf(seed.groups()));
    }

    /** Bounds the work one request can cause: the file's lists are otherwise unlimited. */
    static void checkSize(ProfileSeed seed) {
        int bullets = seed.entries().stream().mapToInt(e -> e.bullets().size()).sum();
        boolean tooMany = seed.entries().size() > MAX_ENTRIES
                || bullets > MAX_BULLETS
                || seed.entries().stream().anyMatch(e -> e.tags().size() > MAX_LIST_ITEMS)
                || (seed.cv() != null && (size(seed.cv().contacts()) > MAX_LIST_ITEMS
                        || size(seed.cv().education()) > MAX_LIST_ITEMS))
                || (seed.preferences() != null && (size(seed.preferences().roles()) > MAX_LIST_ITEMS
                        || size(seed.preferences().cities()) > MAX_LIST_ITEMS
                        || size(seed.preferences().jobTypes()) > MAX_LIST_ITEMS));
        if (tooMany) {
            throw ApiException.badRequest("seed-too-large", "Profile file too large",
                    "a profile file may hold at most " + MAX_ENTRIES + " entries, " + MAX_BULLETS
                            + " bullets and " + MAX_LIST_ITEMS + " items in any list");
        }
    }

    private static int size(List<?> list) {
        return list == null ? 0 : list.size();
    }
}

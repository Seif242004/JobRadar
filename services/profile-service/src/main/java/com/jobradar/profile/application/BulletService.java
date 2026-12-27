package com.jobradar.profile.application;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ProfileSection;
import com.jobradar.profile.application.port.BaseCvRepository;
import com.jobradar.profile.application.port.BulletRepository;
import com.jobradar.profile.application.view.BulletView;
import com.jobradar.profile.domain.BaseCv;
import com.jobradar.profile.domain.Bullet;
import com.jobradar.profile.domain.BulletContent;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.BulletSource;
import com.jobradar.profile.domain.BulletStatus;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bullet use cases. Only changes to active bullets are announced: drafts are invisible to other
 * services until the user confirms them, so creating or discarding a draft publishes nothing.
 */
@Service
public class BulletService {

    private final BulletRepository bullets;
    private final BaseCvRepository baseCvs;
    private final BulletEnricher enricher;
    private final ProfileProvisioningService provisioning;
    private final ProfileChanges changes;
    private final ProfileSettings settings;
    private final Clock clock;

    public BulletService(BulletRepository bullets, BaseCvRepository baseCvs, BulletEnricher enricher,
            ProfileProvisioningService provisioning, ProfileChanges changes, ProfileSettings settings, Clock clock) {
        this.bullets = bullets;
        this.baseCvs = baseCvs;
        this.enricher = enricher;
        this.provisioning = provisioning;
        this.changes = changes;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<BulletView> list(UUID userId, BulletStatus status, BulletSection section) {
        List<Bullet> found = status == null
                ? bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)
                : bullets.findByUserIdAndStatusOrderBySectionAscPositionAscCreatedAtAsc(userId, status);
        return found.stream().filter(b -> section == null || b.section() == section).map(BulletView::of).toList();
    }

    @Transactional(readOnly = true)
    public BulletView get(UUID userId, UUID id) {
        return BulletView.of(owned(userId, id));
    }

    /** A bullet the user typed: active immediately. */
    @Transactional
    public BulletView create(UUID userId, BulletInput input) {
        provisioning.ensureProfile(userId);
        Bullet bullet = add(userId, enricher.toContent(input), BulletStatus.ACTIVE, BulletSource.MANUAL);
        changes.record(userId, ProfileSection.BULLETS);
        return BulletView.of(bullet);
    }

    /**
     * All the lines of a CV the user added, active immediately and announced once: saving them one by one
     * was a request each, and matching scored every job again after each. A line the user already has in that
     * section is skipped, or brought back if it was archived. Returns the ones added or brought back.
     */
    @Transactional
    public List<BulletView> createAll(UUID userId, List<BulletInput> inputs) {
        provisioning.ensureProfile(userId);
        Map<String, Bullet> have = new HashMap<>();
        for (Bullet bullet : bullets.findByUserIdOrderBySectionAscPositionAscCreatedAtAsc(userId)) {
            have.merge(bullet.section() + "|" + bullet.text(), bullet, (a, b) -> a.isActive() ? a : b);
        }
        Map<BulletSection, Integer> next = new EnumMap<>(BulletSection.class);
        Instant now = clock.instant();
        List<Bullet> added = new ArrayList<>();
        for (BulletInput input : inputs) {
            BulletContent content = enricher.toContent(input);
            Bullet existing = have.get(content.section() + "|" + content.text());
            if (existing == null) {
                int position = next.computeIfAbsent(content.section(), s -> bullets.nextPosition(userId, s));
                next.put(content.section(), position + 1);
                existing = bullets.save(Bullet.create(UuidV7.next(clock), userId, content, BulletStatus.ACTIVE,
                        BulletSource.MANUAL, position, now));
                have.put(content.section() + "|" + content.text(), existing);
                added.add(existing);
            } else if (existing.status() == BulletStatus.ARCHIVED) {
                existing.restore(now);
                added.add(existing);
            }
        }
        if (!added.isEmpty()) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return added.stream().map(BulletView::of).toList();
    }

    @Transactional
    public BulletView update(UUID userId, UUID id, BulletInput input) {
        Bullet bullet = owned(userId, id);
        requireNotArchived(bullet);
        bullet.edit(enricher.toContent(input), clock.instant());
        if (bullet.isActive()) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return BulletView.of(bullet);
    }

    /** Deletes the bullet and takes it out of every base CV that used it. */
    @Transactional
    public void delete(UUID userId, UUID id) {
        Bullet bullet = owned(userId, id);
        boolean wasActive = bullet.isActive();
        boolean inBaseCv = removeFromBaseCvs(userId, Set.of(id));
        bullets.delete(bullet);
        Set<ProfileSection> sections = EnumSet.noneOf(ProfileSection.class);
        if (wasActive) {
            sections.add(ProfileSection.BULLETS);
        }
        if (inBaseCv) {
            sections.add(ProfileSection.BASE_CVS);
        }
        changes.record(userId, sections);
    }

    @Transactional
    public BulletView archive(UUID userId, UUID id) {
        Bullet bullet = owned(userId, id);
        if (bullet.status() == BulletStatus.ARCHIVED) {
            return BulletView.of(bullet);
        }
        boolean wasActive = bullet.isActive();
        bullet.archive(clock.instant());
        if (wasActive) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return BulletView.of(bullet);
    }

    @Transactional
    public BulletView restore(UUID userId, UUID id) {
        Bullet bullet = owned(userId, id);
        if (bullet.status() == BulletStatus.ARCHIVED) {
            bullet.restore(clock.instant());
            changes.record(userId, ProfileSection.BULLETS);
        }
        return BulletView.of(bullet);
    }

    /**
     * Positions the given bullets in the given order (0, 1, 2 …). Bullets not listed keep their
     * position, so the UI can reorder one section without sending the others.
     */
    @Transactional
    public List<BulletView> reorder(UUID userId, List<UUID> orderedIds) {
        List<Bullet> found = ownedAll(userId, orderedIds);
        Map<UUID, Bullet> byId = new HashMap<>();
        found.forEach(b -> byId.put(b.id(), b));
        Instant now = clock.instant();
        boolean activeMoved = false;
        int position = 0;
        for (UUID id : new LinkedHashSet<>(orderedIds)) {
            Bullet bullet = byId.get(id);
            int before = bullet.position();
            bullet.moveTo(position++, now);
            activeMoved |= bullet.isActive() && before != bullet.position();
        }
        if (activeMoved) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return new LinkedHashSet<>(orderedIds).stream().map(byId::get).map(BulletView::of).toList();
    }

    /** Turns reviewed drafts into active bullets; ids that are not drafts are ignored. */
    @Transactional
    public List<BulletView> confirmDrafts(UUID userId, List<UUID> ids) {
        Instant now = clock.instant();
        List<Bullet> confirmed = new ArrayList<>();
        for (Bullet bullet : ownedAll(userId, ids)) {
            if (bullet.isDraft()) {
                bullet.confirm(now);
                confirmed.add(bullet);
            }
        }
        if (!confirmed.isEmpty()) {
            changes.record(userId, ProfileSection.BULLETS);
        }
        return confirmed.stream().map(BulletView::of).toList();
    }

    /** Deletes the given drafts, or every draft when {@code ids} is empty. Returns how many went. */
    @Transactional
    public int discardDrafts(UUID userId, List<UUID> ids) {
        List<Bullet> candidates = ids == null || ids.isEmpty()
                ? bullets.findByUserIdAndStatusOrderBySectionAscPositionAscCreatedAtAsc(userId, BulletStatus.DRAFT)
                : ownedAll(userId, ids);
        List<Bullet> drafts = candidates.stream().filter(Bullet::isDraft).toList();
        removeFromBaseCvs(userId, drafts.stream().map(Bullet::id).toList());
        drafts.forEach(bullets::delete);
        return drafts.size();
    }

    /**
     * Drafts proposed by the agent while building a CV with the user in conversation. They wait for
     * the user's confirmation like PDF drafts. Exact duplicates of existing bullets are skipped.
     */
    @Transactional
    public List<BulletView> addAgentDrafts(UUID userId, List<BulletInput> inputs) {
        return addDrafts(userId, inputs.stream().map(enricher::toContent).toList(), BulletSource.AGENT);
    }

    /** Shared by the PDF import and the agent: stores new drafts, skipping texts the user already has. */
    @Transactional
    public List<BulletView> addDrafts(UUID userId, List<BulletContent> contents, BulletSource source) {
        if (contents.size() > settings.maxDraftsPerImport()) {
            throw ApiException.badRequest("too-many-drafts", "Too many drafts",
                    "at most " + settings.maxDraftsPerImport() + " drafts can be added at once");
        }
        provisioning.ensureProfile(userId);
        List<BulletView> created = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (BulletContent content : contents) {
            String key = content.section() + "|" + content.text();
            if (!seen.add(key) || bullets.existsByUserIdAndSectionAndText(userId, content.section(), content.text())) {
                continue;
            }
            created.add(BulletView.of(add(userId, content, BulletStatus.DRAFT, source)));
        }
        return created;
    }

    /** Package-visible for imports that create active bullets directly. */
    Bullet add(UUID userId, BulletContent content, BulletStatus status, BulletSource source) {
        int position = bullets.nextPosition(userId, content.section());
        Bullet bullet = Bullet.create(UuidV7.next(clock), userId, content, status, source, position, clock.instant());
        return bullets.save(bullet);
    }

    Bullet owned(UUID userId, UUID id) {
        return bullets.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Bullet", id));
    }

    /** All the given bullets, or 404 naming the first one that is missing or someone else's. */
    List<Bullet> ownedAll(UUID userId, Collection<UUID> ids) {
        Set<UUID> wanted = new LinkedHashSet<>(ids);
        List<Bullet> found = bullets.findByUserIdAndIdIn(userId, wanted);
        if (found.size() != wanted.size()) {
            Set<UUID> present = new java.util.HashSet<>();
            found.forEach(b -> present.add(b.id()));
            UUID missing = wanted.stream().filter(id -> !present.contains(id)).findFirst().orElseThrow();
            throw ApiException.notFound("Bullet", missing);
        }
        return found;
    }

    private boolean removeFromBaseCvs(UUID userId, Collection<UUID> bulletIds) {
        if (bulletIds.isEmpty()) {
            return false;
        }
        boolean changed = false;
        Instant now = clock.instant();
        for (BaseCv cv : baseCvs.findByUserIdOrderByCreatedAtAsc(userId)) {
            for (UUID bulletId : bulletIds) {
                changed |= cv.removeBullet(bulletId, now);
            }
        }
        return changed;
    }

    private static void requireNotArchived(Bullet bullet) {
        if (bullet.status() == BulletStatus.ARCHIVED) {
            throw ApiException.conflict("bullet-archived", "Bullet is archived",
                    "restore bullet " + bullet.id() + " before editing it");
        }
    }
}

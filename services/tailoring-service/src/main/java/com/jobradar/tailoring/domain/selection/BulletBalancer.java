package com.jobradar.tailoring.domain.selection;

import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a relevance-ordered list of bullet IDs into one that gives a CV its usual shape: several
 * jobs and projects, each with a few bullets, instead of one entry that fills the page (ported from
 * v1).
 *
 * <p>Entries are taken in the order of their best bullet. Each pass hands every entry its next most
 * relevant bullet, so the first bullet of every relevant entry comes before the second bullet of any
 * entry. The page-fit loop then drops from the end, which are the second and third bullets of the
 * least relevant entries. Only IDs that were already selected are returned, and no bullet is changed.
 */
public final class BulletBalancer {

    private final CvShape shape;

    public BulletBalancer(CvShape shape) {
        this.shape = shape;
    }

    public List<UUID> balance(List<UUID> rankedIds, Profile profile) {
        Map<UUID, ProfileBullet> byId = new HashMap<>();
        profile.bullets().forEach(b -> byId.put(b.id(), b));

        // Group by entry (a skill row, or a bullet without a group, is its own group), in order of first appearance.
        Map<String, Group> groups = new LinkedHashMap<>();
        for (UUID id : rankedIds) {
            ProfileBullet bullet = byId.get(id);
            if (bullet == null) {
                continue;
            }
            String key = bullet.group() == null || bullet.section() == BulletSection.SKILL
                    ? "row:" + id
                    : bullet.section() + ":" + bullet.group();
            groups.computeIfAbsent(key, k -> new Group(bullet.section(), new ArrayList<>())).ids().add(id);
        }

        // Jobs first, then only the most relevant projects, then everything else. Within a pass this is
        // also the order in which the page-fit step keeps bullets, so a project bullet goes before a job's.
        List<Group> ordered = new ArrayList<>();
        groups.values().stream().filter(g -> g.section() == BulletSection.EXPERIENCE).forEach(ordered::add);
        groups.values().stream().filter(g -> g.section() == BulletSection.PROJECT).limit(shape.maxProjects())
                .forEach(ordered::add);
        groups.values().stream()
                .filter(g -> g.section() != BulletSection.EXPERIENCE && g.section() != BulletSection.PROJECT)
                .forEach(ordered::add);

        List<UUID> result = new ArrayList<>();
        for (int pass = 0; ; pass++) {
            boolean added = false;
            for (Group group : ordered) {
                if (pass < cap(group.section()) && pass < group.ids().size()) {
                    result.add(group.ids().get(pass));
                    added = true;
                }
            }
            if (!added) {
                return List.copyOf(result);
            }
        }
    }

    /**
     * Appends every selectable bullet the ranking left out, in profile order, after the ranked ones.
     * Used by the deterministic selector so the page-fit step has enough bullets to fill the page.
     */
    public static List<UUID> withRemainder(List<UUID> rankedIds, Profile profile) {
        List<UUID> result = new ArrayList<>(rankedIds);
        java.util.Set<UUID> seen = new java.util.HashSet<>(rankedIds);
        for (ProfileBullet bullet : profile.selectableBullets()) {
            if (seen.add(bullet.id())) {
                result.add(bullet.id());
            }
        }
        return List.copyOf(result);
    }

    private int cap(BulletSection section) {
        return switch (section) {
            case EXPERIENCE -> shape.maxPerExperience();
            case PROJECT -> shape.maxPerProject();
            // Skill rows and ungrouped bullets are groups of one; an awards or education group keeps two lines.
            default -> 2;
        };
    }

    private record Group(BulletSection section, List<UUID> ids) {}
}

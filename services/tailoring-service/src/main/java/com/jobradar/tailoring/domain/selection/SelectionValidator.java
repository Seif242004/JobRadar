package com.jobradar.tailoring.domain.selection;

import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The no-invention validator (guardrail 4, ported from v1's {@code TailoringValidator}).
 *
 * <p>A selection is valid only when every ID is one of the user's own bullets, confirmed
 * ({@code ACTIVE}), listed once, and the counts make a sensible CV. Because a CV is rendered from
 * these IDs and the header alone, a valid selection cannot contain a skill, number or employer the
 * user did not write. A rejected selection is never repaired by guessing: the caller retries the
 * model once with the problems, then replaces the selection with the deterministic one.
 */
public final class SelectionValidator {

    private final SelectionLimits limits;

    public SelectionValidator(SelectionLimits limits) {
        this.limits = limits;
    }

    /**
     * @param ids             the selection, most relevant first
     * @param headlineBullet  a bullet chosen as the headline line, if any; it may not also be a bullet
     */
    public ValidationResult validate(List<UUID> ids, Optional<UUID> headlineBullet, Profile profile) {
        List<String> problems = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return new ValidationResult(List.of("no bullets were selected"));
        }
        Map<UUID, ProfileBullet> byId = new HashMap<>();
        profile.bullets().forEach(b -> byId.put(b.id(), b));

        Set<UUID> seen = new HashSet<>();
        List<ProfileBullet> selected = new ArrayList<>();
        for (UUID id : ids) {
            ProfileBullet bullet = id == null ? null : byId.get(id);
            if (bullet == null) {
                problems.add("bullet " + id + " is not in the profile");
            } else if (!bullet.selectable()) {
                problems.add("bullet " + id + " is not confirmed by the user (" + bullet.status() + ")");
            } else if (!seen.add(id)) {
                problems.add("bullet " + id + " was selected twice");
            } else {
                selected.add(bullet);
            }
        }
        headlineBullet.filter(seen::contains)
                .ifPresent(id -> problems.add("bullet " + id + " is both the headline and a bullet"));
        if (!problems.isEmpty()) {
            return new ValidationResult(problems);
        }
        checkCounts(selected, profile, problems);
        return new ValidationResult(problems);
    }

    private void checkCounts(List<ProfileBullet> selected, Profile profile, List<String> problems) {
        List<ProfileBullet> selectable = profile.selectableBullets();
        int min = Math.min(limits.minBullets(), selectable.size());
        if (selected.size() < min) {
            problems.add("only " + selected.size() + " bullets were selected; select at least " + min);
        }
        if (selected.size() > limits.maxBullets()) {
            problems.add(selected.size() + " bullets were selected; select at most " + limits.maxBullets());
        }
        Map<String, Integer> perGroup = new HashMap<>();
        int skillRows = 0;
        for (ProfileBullet bullet : selected) {
            if (bullet.section() == BulletSection.SKILL) {
                skillRows++;
            } else if (bullet.group() != null) {
                perGroup.merge(bullet.section() + ":" + bullet.group(), 1, Integer::sum);
            }
        }
        perGroup.forEach((group, count) -> {
            if (count > limits.maxPerGroup()) {
                problems.add(count + " bullets from " + group.substring(group.indexOf(':') + 1)
                        + "; select at most " + limits.maxPerGroup() + " per job or project");
            }
        });
        if (skillRows > limits.maxSkillRows()) {
            problems.add(skillRows + " skill rows were selected; select at most " + limits.maxSkillRows());
        }
        boolean profileHasWork = selectable.stream().anyMatch(SelectionValidator::isWork);
        if (profileHasWork && selected.stream().noneMatch(SelectionValidator::isWork)) {
            problems.add("no experience or project bullet was selected");
        }
    }

    private static boolean isWork(ProfileBullet bullet) {
        return bullet.section() == BulletSection.EXPERIENCE || bullet.section() == BulletSection.PROJECT;
    }
}

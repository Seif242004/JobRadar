package com.jobradar.tailoring.domain.selection;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.profile.BulletSection;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Ported from v1's BulletBalancerTests: bullet n of the v1 test is {@code id(n)} here. */
class BulletBalancerTest {

    private final BulletBalancer balancer = new BulletBalancer(CvShape.defaults());

    private static UUID id(int n) {
        return Fixtures.id(Integer.toHexString(0x100 + n));
    }

    private static ProfileBullet b(int n, BulletSection section, String group) {
        return Fixtures.bullet(id(n), section, group, "text " + n, List.of(), 3, n);
    }

    private static Profile profile(ProfileBullet... bullets) {
        return new Profile(Fixtures.USER, Fixtures.header(), List.of(bullets), List.of(), List.of());
    }

    private final Profile profile = profile(
            b(1, BulletSection.EXPERIENCE, "J10"), b(2, BulletSection.EXPERIENCE, "J10"),
            b(3, BulletSection.EXPERIENCE, "J10"), b(4, BulletSection.EXPERIENCE, "J10"),
            b(5, BulletSection.EXPERIENCE, "J11"), b(6, BulletSection.EXPERIENCE, "J11"),
            b(7, BulletSection.PROJECT, "P20"), b(8, BulletSection.PROJECT, "P20"), b(9, BulletSection.PROJECT, "P20"),
            b(10, BulletSection.PROJECT, "P21"),
            b(11, BulletSection.SKILL, null), b(12, BulletSection.SKILL, null));

    private static List<UUID> ids(int... ns) {
        List<UUID> ids = new ArrayList<>();
        for (int n : ns) {
            ids.add(id(n));
        }
        return ids;
    }

    @Test
    void everyEntryGetsItsBestBulletBeforeAnyEntryGetsASecond() {
        // The model ranked all of job 10 first, which would fill a page with one job.
        List<UUID> balanced = balancer.balance(ids(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), profile);
        assertThat(balanced.subList(0, 6)).containsExactlyElementsOf(ids(1, 5, 7, 10, 11, 12));
        // Second bullets follow, then third ones, and nothing beyond the caps.
        assertThat(balanced.subList(6, balanced.size())).containsExactlyElementsOf(ids(2, 6, 8, 3, 9));
    }

    @Test
    void capsBulletsPerJobAndPerProject() {
        assertThat(balancer.balance(ids(1, 2, 3, 4, 7, 8, 9), profile)).containsExactlyInAnyOrderElementsOf(
                ids(1, 2, 3, 7, 8, 9));
    }

    @Test
    void onlyReturnsBulletsThatWereSelected() {
        assertThat(balancer.balance(ids(5, 99), profile)).containsExactlyElementsOf(ids(5));
    }

    @Test
    void theRemainderOfTheProfileFollowsTheRankedPicksWithoutDuplicates() {
        List<UUID> extended = BulletBalancer.withRemainder(ids(5, 1), profile);
        assertThat(extended.subList(0, 2)).containsExactlyElementsOf(ids(5, 1));
        assertThat(extended).hasSize(12).doesNotHaveDuplicates();
        assertThat(extended.subList(2, extended.size())).containsExactlyElementsOf(ids(2, 3, 4, 6, 7, 8, 9, 10, 11, 12));
    }

    @Test
    void everyJobIsKeptButOnlyTheMostRelevantProjectsAre() {
        Profile many = profile(
                b(1, BulletSection.PROJECT, "P30"), b(2, BulletSection.PROJECT, "P31"), b(3, BulletSection.PROJECT, "P32"),
                b(4, BulletSection.PROJECT, "P33"), b(5, BulletSection.PROJECT, "P34"), b(6, BulletSection.PROJECT, "P35"),
                b(7, BulletSection.EXPERIENCE, "J40"), b(8, BulletSection.EXPERIENCE, "J41"),
                b(9, BulletSection.SKILL, null));
        // The model liked the projects best, but jobs still come first and only four projects stay.
        assertThat(balancer.balance(ids(1, 2, 3, 4, 5, 6, 7, 8, 9), many))
                .containsExactlyElementsOf(ids(7, 8, 1, 2, 3, 4, 9));
    }
}

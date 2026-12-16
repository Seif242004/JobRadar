package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import com.jobradar.tailoring.domain.TailorTrigger;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserErasureTest {

    @Test
    void erasesTheUsersRowsAndPdfsAndNobodyElses() {
        Harness harness = new Harness();
        UUID other = Fixtures.id("0f0f");
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        CvVersion mine = harness.runner.run(harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null,
                TailorTrigger.AUTO), Fixtures.profile(), Fixtures.posting());
        CvVersion theirs = harness.runner.createPending(other, Fixtures.posting(), null, TailorTrigger.AUTO);
        harness.storage.put("cv/" + other + "/x.pdf", new byte[] {1});
        harness.requests.save(Fixtures.USER, "k", new TailorRequestStore.Stored("h", mine.id()), Fixtures.NOW,
                Fixtures.NOW);
        harness.reports.replace(other, Fixtures.POSTING, List.of(), Fixtures.NOW);

        new UserErasure(harness.versions, harness.reports, harness.requests, harness.storage, harness.tx)
                .erase(Fixtures.USER);

        assertThat(harness.versions.rows.keySet()).containsExactly(theirs.id());
        assertThat(harness.storage.objects.keySet()).containsExactly("cv/" + other + "/x.pdf");
        assertThat(harness.requests.rows).isEmpty();
        assertThat(harness.reports.rows).singleElement().extracting(Fakes.Reports.Row::userId).isEqualTo(other);
    }
}

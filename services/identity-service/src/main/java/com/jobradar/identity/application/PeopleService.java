package com.jobradar.identity.application;

import com.jobradar.identity.application.port.PeopleReader;
import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;

/** The admin's overview and list of people. Read-only. */
@Service
@Transactional(readOnly = true)
public class PeopleService {

    /** More than the free deploy is meant to hold; past it, the search finds the rest. */
    static final int MAX_PEOPLE = 200;

    private final PeopleReader reader;
    private final Clock clock;
    private final long databaseLimitBytes;

    public PeopleService(PeopleReader reader, Clock clock,
            @Value("${jobradar.identity.database-limit}") DataSize databaseLimit) {
        this.reader = reader;
        this.clock = clock;
        this.databaseLimitBytes = databaseLimit.toBytes();
    }

    public People.Overview overview() {
        Instant now = clock.instant();
        People.Counts counts = reader.count(now.minus(Duration.ofDays(7)), now);
        return new People.Overview(counts.people(), counts.seenThisWeek(), counts.joinedThisWeek(), counts.openInvites(),
                reader.databaseBytes(), databaseLimitBytes,
                Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()));
    }

    public People.Page people(String query) {
        Instant now = clock.instant();
        List<People.Person> found = reader.find(query == null ? "" : query.strip(), MAX_PEOPLE);
        return new People.Page(found, reader.count(now.minus(Duration.ofDays(7)), now).people());
    }
}

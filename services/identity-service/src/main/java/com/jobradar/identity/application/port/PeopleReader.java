package com.jobradar.identity.application.port;

import com.jobradar.identity.application.People;
import java.time.Instant;
import java.util.List;

/** Reads for the admin's pages: accounts with when they were last seen, and how full the database is. */
public interface PeopleReader {

    /** Accounts that are not deleted, newest first; {@code query} matches a part of the name or address. */
    List<People.Person> find(String query, int limit);

    /** Counts since {@code weekAgo}. */
    People.Counts count(Instant weekAgo, Instant now);

    long databaseBytes();
}

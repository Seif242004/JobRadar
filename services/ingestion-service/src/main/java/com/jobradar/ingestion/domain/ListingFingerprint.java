package com.jobradar.ingestion.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

/**
 * A short digest of everything a listing would store. A board is read every hour and almost all of its
 * postings are the same as an hour ago; comparing this one value tells so without reading the stored
 * posting (its whole description included) back from the database.
 *
 * <p>The publication time counts only as stated or not: boards re-date their postings, and the catalog
 * keeps the earliest date anyway.
 */
public final class ListingFingerprint {

    /** Part of the digest, so a change to the rules above makes every posting count as changed once. */
    private static final String VERSION = "1";

    private ListingFingerprint() {}

    public static String of(PreparedPosting p) {
        MessageDigest digest = sha256();
        add(digest, VERSION);
        add(digest, p.companyName());
        add(digest, p.title());
        add(digest, p.location());
        add(digest, p.remotePolicy());
        add(digest, p.level());
        add(digest, p.jobType());
        add(digest, p.description());
        add(digest, p.apply().applyUrl());
        add(digest, p.apply().channel());
        add(digest, p.apply().applyEmail());
        add(digest, p.apply().sourceUrl());
        add(digest, p.contentHash());
        add(digest, p.postedAt() != null);
        add(digest, p.deadline());
        add(digest, p.trust().score());
        add(digest, p.trust().flags());
        // 128 bits: plenty to tell two versions of one posting apart, in half the space.
        return HexFormat.of().formatHex(digest.digest(), 0, 16);
    }

    /** Length first, so ("ab", "c") and ("a", "bc") differ; null and "" differ too. */
    private static void add(MessageDigest digest, Object value) {
        if (value == null) {
            digest.update((byte) 0);
            return;
        }
        byte[] bytes = (value instanceof Instant i ? Long.toString(i.toEpochMilli()) : value.toString())
                .getBytes(StandardCharsets.UTF_8);
        digest.update((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
        digest.update(bytes);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

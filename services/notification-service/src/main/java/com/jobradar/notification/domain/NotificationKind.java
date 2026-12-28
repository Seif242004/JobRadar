package com.jobradar.notification.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * What a notification is about, and therefore where it may go. Push-worthy kinds go to external
 * channels; activity in the application lifecycle stays in the app, because the user caused most of
 * it and a phone buzz for it would be noise.
 */
public enum NotificationKind {
    /** Strong, fresh match with a tailored CV ready: the one alert worth interrupting for. */
    APPLY_NOW(EnumSet.allOf(ChannelKind.class), true),
    /** A hot match without a CV (yet): a normal push. */
    MATCH(EnumSet.of(ChannelKind.NTFY, ChannelKind.TELEGRAM, ChannelKind.WEB_PUSH), true),
    /** Several warm matches collected over a few hours. */
    WARM_BATCH(EnumSet.of(ChannelKind.NTFY, ChannelKind.TELEGRAM, ChannelKind.WEB_PUSH), true),
    /** A job the user saved closes within two days. */
    SAVED_CLOSING(EnumSet.of(ChannelKind.NTFY, ChannelKind.TELEGRAM, ChannelKind.WEB_PUSH), true),
    /** An interview the user planned is within a day. Theirs to miss, so it never waits behind the push cap. */
    INTERVIEW(EnumSet.of(ChannelKind.NTFY, ChannelKind.TELEGRAM, ChannelKind.WEB_PUSH), false),
    /** The morning summary; one per day, so it does not count towards the push cap. */
    DIGEST(EnumSet.allOf(ChannelKind.class), false),
    /** The copilot (or the user) proposed an application that waits for approval. */
    PROPOSED(EnumSet.noneOf(ChannelKind.class), false),
    /** An approved application left the system. */
    SENT(EnumSet.noneOf(ChannelKind.class), false),
    /** The employer answered: replied, interview or offer. */
    REPLY(EnumSet.noneOf(ChannelKind.class), false),
    /** Any other lifecycle change worth showing, such as a rejection. */
    STATUS_CHANGED(EnumSet.noneOf(ChannelKind.class), false),
    /** An application has had no answer for a while; time to follow up. */
    FOLLOW_UP(EnumSet.noneOf(ChannelKind.class), false);

    private final EnumSet<ChannelKind> channels;
    private final boolean countsTowardCap;

    NotificationKind(EnumSet<ChannelKind> channels, boolean countsTowardCap) {
        this.channels = channels;
        this.countsTowardCap = countsTowardCap;
    }

    /** External channels this kind may use; empty means in-app only. */
    public Set<ChannelKind> channels() {
        return EnumSet.copyOf(channels);
    }

    public boolean mayUse(ChannelKind channel) {
        return channels.contains(channel);
    }

    /** Whether a push of this kind uses up one of the user's daily pushes. */
    public boolean countsTowardCap() {
        return countsTowardCap;
    }
}

package com.jobradar.notification.application;

/**
 * A channel send failed. Transient failures (timeouts, 5xx, 429) are retried with back-off; a
 * permanent one (a rejected request) is not, and {@code subscriptionGone} also switches the
 * subscription off (an expired push subscription, a user who blocked the bot).
 */
public class ChannelException extends Exception {

    private final boolean permanent;
    private final boolean subscriptionGone;

    private ChannelException(String message, boolean permanent, boolean subscriptionGone, Throwable cause) {
        super(message, cause);
        this.permanent = permanent;
        this.subscriptionGone = subscriptionGone;
    }

    public static ChannelException transientFailure(String message, Throwable cause) {
        return new ChannelException(message, false, false, cause);
    }

    public static ChannelException transientFailure(String message) {
        return new ChannelException(message, false, false, null);
    }

    public static ChannelException permanent(String message) {
        return new ChannelException(message, true, false, null);
    }

    public static ChannelException subscriptionGone(String message) {
        return new ChannelException(message, true, true, null);
    }

    /** Maps an HTTP status the usual way: 404/410 gone, 408/429/5xx transient, other 4xx permanent. */
    public static ChannelException fromHttpStatus(String channel, int status) {
        String message = channel + " answered HTTP " + status;
        if (status == 404 || status == 410) {
            return subscriptionGone(message);
        }
        if (status == 408 || status == 429 || status >= 500) {
            return transientFailure(message);
        }
        return permanent(message);
    }

    public boolean permanent() {
        return permanent;
    }

    public boolean subscriptionGone() {
        return subscriptionGone;
    }
}

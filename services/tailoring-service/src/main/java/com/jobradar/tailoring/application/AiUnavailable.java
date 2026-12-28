package com.jobradar.tailoring.application;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.application.port.DownstreamException;
import org.springframework.http.HttpStatus;

/**
 * No AI answer for this request, with the reason as the problem's slug, so the website can say what really
 * happened: a server with no model needs a key, a busy one needs another try, and a spent budget needs a day.
 */
public class AiUnavailable extends ApiException {

    /** No provider has a key: nothing was asked. */
    public static final String NOT_SET_UP = "no-model-set-up";
    /** The model was asked and failed, was rate limited or took too long. */
    public static final String BUSY = "ai-busy";
    /** Today's calls are used up. Not a 429: the website waits a moment and repeats those by itself. */
    public static final String LIMIT = "ai-limit";
    /** The model answered, twice, with nothing that keeps to the rules. */
    public static final String NO_USE = "ai-no-use";

    private final String reason;

    private AiUnavailable(String reason, String title, String detail) {
        super(HttpStatus.SERVICE_UNAVAILABLE, reason, title, detail);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }

    public static AiUnavailable notSetUp() {
        return new AiUnavailable(NOT_SET_UP, "No AI model",
                "The server has no key for an AI model.");
    }

    public static AiUnavailable noUse() {
        return new AiUnavailable(NO_USE, "No usable answer",
                "The AI answered, but not in a way that keeps to the facts.");
    }

    public static AiUnavailable because(DownstreamException e) {
        return switch (e.reason() == null ? "" : e.reason()) {
            case DownstreamException.NOT_SET_UP -> notSetUp();
            case DownstreamException.BUDGET_EXHAUSTED -> new AiUnavailable(LIMIT,
                    "AI limit reached", "Today's AI answers are used up.");
            default -> new AiUnavailable(BUSY, "AI not answering",
                    "The AI model did not answer in time.");
        };
    }
}

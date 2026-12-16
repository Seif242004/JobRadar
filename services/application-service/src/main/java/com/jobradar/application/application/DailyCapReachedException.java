package com.jobradar.application.application;

import com.jobradar.starter.web.ApiException;
import java.time.Instant;
import org.springframework.http.HttpStatus;

/** The 409 {@code daily-cap-reached} problem, carrying the numbers the UI shows next to it. */
public class DailyCapReachedException extends ApiException {

    private final int cap;
    private final long used;
    private final Instant resetsAt;

    public DailyCapReachedException(int cap, long used, Instant resetsAt) {
        super(HttpStatus.CONFLICT, Problems.DAILY_CAP_REACHED, "Daily application cap reached",
                Problems.dailyCapDetail(cap, used, resetsAt));
        this.cap = cap;
        this.used = used;
        this.resetsAt = resetsAt;
    }

    public int cap() {
        return cap;
    }

    public long used() {
        return used;
    }

    public Instant resetsAt() {
        return resetsAt;
    }
}

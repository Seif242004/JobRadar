package com.jobradar.contracts;

import com.jobradar.contracts.events.ApplicationApproved;
import com.jobradar.contracts.events.ApplicationProposed;
import com.jobradar.contracts.events.ApplicationSent;
import com.jobradar.contracts.events.ApplicationStatusChanged;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.FeedbackRecorded;
import com.jobradar.contracts.events.InterviewSoon;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.contracts.events.PostingClosed;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.contracts.events.ProfileChanged;
import com.jobradar.contracts.events.SavedJobClosing;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.contracts.events.UserRegistered;
import java.util.Map;
import java.util.Optional;

/** Maps an envelope's {@code type} to its payload record, so consumers can deserialize {@code data}. */
public final class EventTypes {

    private static final Map<String, Class<? extends DomainEvent>> TYPES = Map.ofEntries(
            Map.entry(UserRegistered.TYPE, UserRegistered.class),
            Map.entry(UserDeleted.TYPE, UserDeleted.class),
            Map.entry(ProfileChanged.TYPE, ProfileChanged.class),
            Map.entry(PostingIngested.TYPE, PostingIngested.class),
            Map.entry(PostingUpdated.TYPE, PostingUpdated.class),
            Map.entry(PostingClosed.TYPE, PostingClosed.class),
            Map.entry(MatchScored.TYPE, MatchScored.class),
            Map.entry(SavedJobClosing.TYPE, SavedJobClosing.class),
            Map.entry(FeedbackRecorded.TYPE, FeedbackRecorded.class),
            Map.entry(CvTailored.TYPE, CvTailored.class),
            Map.entry(ApplicationProposed.TYPE, ApplicationProposed.class),
            Map.entry(ApplicationApproved.TYPE, ApplicationApproved.class),
            Map.entry(ApplicationSent.TYPE, ApplicationSent.class),
            Map.entry(InterviewSoon.TYPE, InterviewSoon.class),
            Map.entry(ApplicationStatusChanged.TYPE, ApplicationStatusChanged.class));

    private EventTypes() {}

    public static Optional<Class<? extends DomainEvent>> classOf(String type) {
        return Optional.ofNullable(TYPES.get(type));
    }

    public static Map<String, Class<? extends DomainEvent>> all() {
        return TYPES;
    }
}

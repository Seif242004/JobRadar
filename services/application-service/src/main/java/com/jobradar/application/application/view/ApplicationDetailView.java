package com.jobradar.application.application.view;

import java.util.List;

/** {@code GET /applications/{id}}: the application, its full history and its follow-ups. */
public record ApplicationDetailView(ApplicationView application, List<HistoryView> history,
        List<FollowUpView> followUps, boolean ghostSuggested) {}

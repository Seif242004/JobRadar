package com.jobradar.application.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.jobradar.application.application.view.ApplicationDetailView;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.FollowUpView;
import com.jobradar.application.application.view.HistoryView;
import java.util.List;

/** {@code GET /applications/{id}}: the list item's fields plus the full history and follow-ups. */
record ApplicationDetailResponse(@JsonUnwrapped ApplicationView application, List<HistoryView> history,
        List<FollowUpView> followUps, boolean ghostSuggested) {

    static ApplicationDetailResponse of(ApplicationDetailView view) {
        return new ApplicationDetailResponse(view.application(), view.history(), view.followUps(),
                view.ghostSuggested());
    }
}

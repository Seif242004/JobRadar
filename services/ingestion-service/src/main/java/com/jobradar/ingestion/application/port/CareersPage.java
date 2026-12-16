package com.jobradar.ingestion.application.port;

import java.util.List;
import java.util.Optional;

/**
 * What a careers page offers: the ATS board behind it, if JobRadar can read one, and the e-mail
 * addresses it publishes for applicants (jobs@, careers@…), which help when there is no board.
 */
public record CareersPage(Optional<CareersBoard> board, List<String> contactEmails) {

    public CareersPage {
        board = board == null ? Optional.empty() : board;
        contactEmails = contactEmails == null ? List.of() : List.copyOf(contactEmails);
    }
}

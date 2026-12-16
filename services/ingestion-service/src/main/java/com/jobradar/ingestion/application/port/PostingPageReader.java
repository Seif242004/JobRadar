package com.jobradar.ingestion.application.port;

import com.jobradar.ingestion.domain.RawPosting;
import java.net.URI;

/** Turns a job URL the user pasted into a posting: through the ATS's API when it is a known ATS, else from the page. */
public interface PostingPageReader {

    /** @throws PageReadException when the page may not or cannot be read, or holds no posting */
    RawPosting read(URI url);
}

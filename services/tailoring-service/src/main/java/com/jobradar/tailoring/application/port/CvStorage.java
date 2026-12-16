package com.jobradar.tailoring.application.port;

import java.io.InputStream;
import java.util.Optional;

/**
 * Object storage for rendered PDFs, keyed {@code cv/<userId>/<cvVersionId>.pdf}. S3 (MinIO locally)
 * in deployments, the local filesystem in development and tests.
 */
public interface CvStorage {

    /** @throws StorageException when the store cannot be written */
    void put(String key, byte[] pdf);

    /** The stored PDF, empty when there is none; the caller closes the stream. */
    Optional<InputStream> open(String key);

    /** Deletes every object under the prefix ({@code cv/<userId>/}); returns how many were deleted. */
    int deletePrefix(String prefix);

    class StorageException extends RuntimeException {
        public StorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

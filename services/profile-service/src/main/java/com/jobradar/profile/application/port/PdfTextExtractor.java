package com.jobradar.profile.application.port;

/** Pulls the reading-order text out of a PDF. */
public interface PdfTextExtractor {

    /**
     * @throws UnreadablePdfException when the bytes are not a PDF, are encrypted, or are damaged
     */
    String extractText(byte[] pdf);

    /** The file could not be read as a PDF. */
    final class UnreadablePdfException extends RuntimeException {

        public UnreadablePdfException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

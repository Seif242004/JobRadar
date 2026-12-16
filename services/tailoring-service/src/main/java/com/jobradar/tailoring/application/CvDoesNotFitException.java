package com.jobradar.tailoring.application;

/** Even the header with a single bullet overflows one page: the profile's fixed parts are too long. */
public class CvDoesNotFitException extends RuntimeException {

    public CvDoesNotFitException(String message) {
        super(message);
    }
}

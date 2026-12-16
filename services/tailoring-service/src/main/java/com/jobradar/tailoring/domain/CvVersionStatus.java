package com.jobradar.tailoring.domain;

/** A CV version is created as PENDING, then becomes READY (PDF stored) or FAILED. */
public enum CvVersionStatus {
    PENDING,
    READY,
    FAILED
}

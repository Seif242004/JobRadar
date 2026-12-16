package com.jobradar.tailoring.application.port;

/** Extracts the text layer of a PDF the way an applicant tracking system's parser reads it. */
public interface PdfTextReader {

    String text(byte[] pdf);
}

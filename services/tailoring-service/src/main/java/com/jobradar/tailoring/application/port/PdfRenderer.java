package com.jobradar.tailoring.application.port;

import com.jobradar.tailoring.domain.cv.CvDocument;

/** Lays a CV document out on A4 pages. Implementations add no text of their own except headings. */
public interface PdfRenderer {

    RenderedPdf render(CvDocument document);
}

package com.jobradar.tailoring.infra.pdf;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Typst first, PDFBox when Typst fails (a missing font, a crash, a timeout). A CV in a slightly
 * plainer layout is worth more to the user than no CV. The version records which renderer it got.
 */
public class FallbackPdfRenderer implements PdfRenderer {

    private static final Logger log = LoggerFactory.getLogger(FallbackPdfRenderer.class);

    private final PdfRenderer primary;
    private final PdfRenderer fallback;

    public FallbackPdfRenderer(PdfRenderer primary, PdfRenderer fallback) {
        this.primary = primary;
        this.fallback = fallback;
    }

    @Override
    public RenderedPdf render(CvDocument document) {
        try {
            return primary.render(document);
        } catch (RuntimeException e) {
            log.warn("Primary renderer failed, using the fallback: {}", e.getMessage());
            return fallback.render(document);
        }
    }
}

package com.jobradar.profile.infra.pdf;

import com.jobradar.profile.application.port.PdfTextExtractor;
import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/**
 * Extracts text with Apache PDFBox. Sorting by position matters for CVs: two-column layouts and text
 * written out of order would otherwise interleave lines. Memory is capped so a hostile PDF cannot
 * exhaust the heap; the upload size limit bounds the input as well.
 */
@Component
class PdfBoxTextExtractor implements PdfTextExtractor {

    private static final long MAX_MAIN_MEMORY_BYTES = 64L * 1024 * 1024;
    private static final int MAX_PAGES = 10;

    @Override
    public String extractText(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdf), "",
                MemoryUsageSetting.setupMainMemoryOnly(MAX_MAIN_MEMORY_BYTES).streamCache)) {
            if (document.isEncrypted() && !document.getCurrentAccessPermission().canExtractContent()) {
                throw new UnreadablePdfException("the PDF does not allow text extraction", null);
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setStartPage(1);
            stripper.setEndPage(Math.min(MAX_PAGES, document.getNumberOfPages()));
            return stripper.getText(document);
        } catch (IOException e) {
            throw new UnreadablePdfException("could not read PDF", e);
        }
    }
}

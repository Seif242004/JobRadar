package com.jobradar.tailoring.infra.pdf;

import com.jobradar.tailoring.application.port.PdfTextReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * The PDF's text layer as a parser reads it. The ATS score is computed from this, not from the
 * document model, so anything the renderer lost or garbled lowers the score instead of hiding.
 */
public class PdfBoxTextReader implements PdfTextReader {

    @Override
    public String text(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            // Visual order: a title and its right-aligned dates come out on one line.
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        } catch (IOException e) {
            throw new UncheckedIOException("could not read the PDF's text", e);
        }
    }
}

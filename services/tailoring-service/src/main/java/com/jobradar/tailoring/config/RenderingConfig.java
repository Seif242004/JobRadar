package com.jobradar.tailoring.config;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.PdfTextReader;
import com.jobradar.tailoring.infra.pdf.FallbackPdfRenderer;
import com.jobradar.tailoring.infra.pdf.PdfBoxRenderer;
import com.jobradar.tailoring.infra.pdf.PdfBoxTextReader;
import com.jobradar.tailoring.infra.pdf.TypstLocator;
import com.jobradar.tailoring.infra.pdf.TypstRenderer;
import java.nio.file.Path;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Typst when its binary is there (v1's template, the nicer layout), backed by PDFBox when a compile
 * fails; PDFBox alone otherwise, which needs nothing installed, so the image works as built.
 */
@Configuration(proxyBeanMethods = false)
public class RenderingConfig {

    private static final Logger log = LoggerFactory.getLogger(RenderingConfig.class);

    @Bean
    PdfRenderer pdfRenderer(TailoringProperties properties) {
        PdfBoxRenderer pdfBox = new PdfBoxRenderer();
        Optional<Path> typst = TypstLocator.locate(properties.typstPath(), System.getenv("PATH"));
        if (typst.isEmpty()) {
            log.info("Typst not found ({}); CVs are rendered with PDFBox", properties.typstPath());
            return pdfBox;
        }
        log.info("CVs are rendered with Typst at {}", typst.get());
        return new FallbackPdfRenderer(new TypstRenderer(typst.get(), properties.typstTimeout()), pdfBox);
    }

    @Bean
    PdfTextReader pdfTextReader() {
        return new PdfBoxTextReader();
    }
}

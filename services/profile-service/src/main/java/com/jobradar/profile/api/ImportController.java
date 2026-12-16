package com.jobradar.profile.api;

import com.jobradar.profile.application.CvPdfImportService;
import com.jobradar.profile.application.SeedImportService;
import com.jobradar.profile.application.imports.ProfileSeed;
import com.jobradar.starter.security.CurrentUser;
import com.jobradar.starter.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/profiles/me/import")
@Tag(name = "Import", description = "v1 seed files and CV PDFs")
class ImportController {

    private final SeedImportService seeds;
    private final CvPdfImportService pdfs;

    ImportController(SeedImportService seeds, CvPdfImportService pdfs) {
        this.seeds = seeds;
        this.pdfs = pdfs;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Import a v1 seed file; the same content twice is a no-op")
    public SeedImportService.Result importSeed(CurrentUser user, @RequestBody ProfileSeed seed) {
        return seeds.importSeed(user.id(), seed);
    }

    @PostMapping(path = "/cv-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Upload a CV PDF (at most 5 MB); its bullets come back as drafts to confirm")
    public CvPdfImportService.Result importPdf(CurrentUser user, @RequestPart("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw ApiException.badRequest("empty-file", "Empty file", "the uploaded file is empty");
        }
        try {
            return pdfs.importPdf(user.id(), file.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

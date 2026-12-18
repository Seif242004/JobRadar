package com.jobradar.ingestion.api;

import com.jobradar.ingestion.application.CompanySiteService;
import com.jobradar.ingestion.application.port.CompanySite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** A look at a company's website for the cold e-mail draft; read once, nothing stored. */
@RestController
class CompanySiteController {

    private final CompanySiteService sites;

    CompanySiteController(CompanySiteService sites) {
        this.sites = sites;
    }

    record SiteBody(@NotBlank @Size(max = 2048) String url) {}

    @PostMapping("/postings/company-site")
    CompanySite read(@Valid @RequestBody SiteBody body) {
        return sites.read(body.url());
    }
}

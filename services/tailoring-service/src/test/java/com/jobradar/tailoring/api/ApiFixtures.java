package com.jobradar.tailoring.api;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.CvVersion;
import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.TailorTrigger;
import java.util.List;
import java.util.UUID;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

final class ApiFixtures {

    static final UUID USER = Fixtures.USER;
    static final UUID VERSION = UUID.fromString("0193e0a0-0000-7000-8000-00000000c0f1");

    private ApiFixtures() {}

    static RequestPostProcessor user() {
        return SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j -> j.subject(USER.toString()).claim("roles", List.of("USER")));
    }

    static RequestPostProcessor service() {
        return SecurityMockMvcRequestPostProcessors.jwt()
                .jwt(j -> j.subject("application-service").claim("scope", "internal"));
    }

    static CvVersion ready() {
        return new CvVersion(VERSION, USER, Fixtures.POSTING, Fixtures.BACKEND_CV, List.of(Fixtures.E1, Fixtures.E2),
                "Computer engineering student", 78.5, List.of("Java", "Docker"), List.of("Kubernetes"),
                "cv/" + USER + "/" + VERSION + ".pdf", 1, "pdfbox", CvVersionStatus.READY, null, SelectionMethod.LLM,
                "qwen", TailorTrigger.ON_DEMAND, "Backend Engineering Intern", "Initech", Fixtures.NOW, Fixtures.NOW);
    }

    static CvVersion pending() {
        return CvVersion.pending(VERSION, USER, Fixtures.posting(), null, TailorTrigger.ON_DEMAND, Fixtures.NOW);
    }
}

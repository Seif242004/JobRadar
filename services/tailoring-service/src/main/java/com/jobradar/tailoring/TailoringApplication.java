package com.jobradar.tailoring;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** One-page CV per strong match from the user's own bullets; no-invention validator; ATS report. See docs/v2/03-services.md. */
@SpringBootApplication
public class TailoringApplication {

    public static void main(String[] args) {
        SpringApplication.run(TailoringApplication.class, args);
    }
}

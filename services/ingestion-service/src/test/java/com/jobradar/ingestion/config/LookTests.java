package com.jobradar.ingestion.config;

import com.jobradar.ingestion.infra.http.JdkHttpFetcher;
import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "LIVE_SOURCES", matches = ".+")
class LookTests {
    @Test
    void look() throws Exception {
        var r = new JdkHttpFetcher(Duration.ofSeconds(10), Duration.ofSeconds(20), false).get(URI.create("https://pwc.wd3.myworkdayjobs.com/Global_Experienced_Careers/job/Cairo/ETIC--Java-Full-Stack-developer---Senior-Associate_781468WD"),
                Map.of("Accept", "text/html,application/xhtml+xml,application/xml"));
        Files.writeString(Path.of("target", "look.txt"), "LOOK " + r.status() + " " + r.body().replaceAll("\\s+", " ") + "\n");
    }
}

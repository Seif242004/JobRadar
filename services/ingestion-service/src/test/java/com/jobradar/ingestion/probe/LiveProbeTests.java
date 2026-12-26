package com.jobradar.ingestion.probe;
import com.jobradar.ingestion.infra.http.*;
import com.jobradar.ingestion.infra.source.PublicBoardConnector;
import com.jobradar.ingestion.support.Sources;
import java.nio.file.*; import java.time.*; import java.util.*;
import org.junit.jupiter.api.Test;
class LiveProbeTests {
    @Test void live() throws Exception {
        var http = new JdkHttpFetcher(Duration.ofSeconds(10), Duration.ofSeconds(30), false);
        var limiter = new HostRateLimiter(Clock.systemUTC(), d -> Thread.sleep(d.toMillis()));
        var robots = new RobotsCache(http, limiter, Clock.systemUTC(), Duration.ofHours(1), 15);
        String yml = Files.readString(Path.of("src/main/resources/application.yml"));
        for (String key : List.of("successfactors:vodafone", "successfactors:capgemini")) {
            String block = yml.substring(yml.indexOf("- key: " + key)); Map<String, Object> config = new HashMap<>();
            for (String line : block.substring(block.indexOf("config:") + 8).split("\n")) { if (!line.startsWith("          ")) break; int c = line.indexOf(": "); config.put(line.substring(0, c).strip(), line.substring(c + 2).strip().replaceAll("^'|'$", "")); }
            long t = System.nanoTime();
            var found = new PublicBoardConnector("successfactors", http, limiter, robots, Clock.systemUTC()).fetch(Sources.of(key, "successfactors", config));
            System.out.println("PROBE " + key + " " + found.size() + " in " + (System.nanoTime() - t) / 1_000_000_000 + " s");
            found.forEach(p -> System.out.println("PROBE   " + p.externalId() + " | " + p.title() + " | " + p.companyName() + " | " + p.location() + " | " + p.postedAt() + " | " + (p.description() == null ? 0 : p.description().length()) + " | " + p.applyUrl()));
        }
    }
}

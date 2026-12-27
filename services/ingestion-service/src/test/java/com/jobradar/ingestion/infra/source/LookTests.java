package com.jobradar.ingestion.infra.source;

import com.jobradar.ingestion.infra.http.*;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "LIVE_SOURCES", matches = ".+")
class LookTests {
    @Test
    void look() throws Exception {
        Clock clock = Clock.systemUTC();
        var http = new JdkHttpFetcher(Duration.ofSeconds(10), Duration.ofSeconds(30), false);
        var limiter = HostRateLimiter.realTime(clock);
        var reader = new PublicBoardConnector("careers", http, limiter, new RobotsCache(http, limiter, clock, Duration.ofHours(1), 10), clock);
        List<Future<String>> all = new ArrayList<>();
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String site : "intel.wd1/External valeo.wd3/valeo_jobs pfizer.wd1/PfizerCareers cadence.wd1/External_Careers analogdevices.wd1/External nxp.wd3/careers marvell.wd1/MarvellCareers redhat.wd5/jobs broadcom.wd1/External_Career lseg.wd3/Careers rockwellautomation.wd1/External_Rockwell_Automation kone.wd3/Careers sec.wd3/Samsung_Careers".split(" ")) {
                all.add(threads.submit(() -> {
                    String url = "https://" + site.replaceFirst("/", ".myworkdayjobs.com/") + "/siteMap.xml";
                    try {
                        List<String> any = reader.fromSitemap(URI.create(url), Pattern.compile("/job/"), Pattern.compile("."), 10);
                        List<String> egypt = any.stream().filter(u -> u.matches("(?i).*/job/[^/]*(cairo|egypt|giza|alexandria|new-cairo|october|EGY)[^/]*/.*")).toList();
                        return site + " " + any.size() + " jobs, " + egypt.size() + " in Egypt\nLOOK  " + String.join("\nLOOK  ", egypt.stream().limit(60).map(u -> u.substring(u.indexOf("/job/"))).toList());
                    } catch (RuntimeException e) {
                        return site + " " + e;
                    }
                }));
            }
        }
        StringBuilder out = new StringBuilder();
        for (var f : all) out.append("LOOK ").append(f.get()).append("\n");
        Files.writeString(Path.of("target", "look.txt"), out);
    }
}

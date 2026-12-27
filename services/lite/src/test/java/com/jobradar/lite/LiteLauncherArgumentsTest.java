package com.jobradar.lite;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LiteLauncherArgumentsTest {

    private static final Map<String, String> ENV = Map.of("DATABASE_URL", "postgresql://u:pw@host:5432/postgres");

    private static List<String> argsFor(String service, Map<String, String> env) {
        LiteLauncher.Service s = LiteLauncher.SERVICES.stream().filter(x -> x.name().equals(service)).findFirst()
                .orElseThrow();
        return List.of(LiteLauncher.arguments(s, LiteSettings.from(env), env));
    }

    @Test
    void theCopilotAsksForRealModelsOnly() {
        assertThat(argsFor("agent", ENV)).contains("--AGENT_LLM_PROFILE=assistant", "--AGENT_TASK_PROFILE=assistant");
    }

    @Test
    void aProfileTheHostSetsIsKept() {
        var env = new HashMap<>(ENV);
        env.put("AGENT_LLM_PROFILE", "fast");
        assertThat(argsFor("agent", env)).doesNotContain("--AGENT_LLM_PROFILE=assistant")
                .contains("--AGENT_TASK_PROFILE=assistant");
    }

    @Test
    void noThreadWaitsForAnEventToBeHandled() {
        for (LiteLauncher.Service service : LiteLauncher.SERVICES) {
            assertThat(argsFor(service.name(), ENV)).contains("--spring.modulith.events.completion=in-interceptor");
        }
    }

    @Test
    void aRefreshKeepsOneIngestionConnectionFreeForTheOthers() {
        Map<String, String> refresh = new HashMap<>(ENV);
        refresh.put("JOBRADAR_MODE", "refresh");
        assertThat(argsFor("ingestion", refresh)).contains("--jobradar.ingestion.concurrent-stores=1");
        refresh.put("LITE_DB_POOL_SIZE", "4");
        assertThat(argsFor("ingestion", refresh)).contains("--jobradar.ingestion.concurrent-stores=3");
        assertThat(argsFor("ingestion", ENV)).noneMatch(a -> a.contains("concurrent-stores"));
    }

    @Test
    void aRefreshReusesItsConnectionsAndLooksForDueSourcesRarely() {
        Map<String, String> refresh = new HashMap<>(ENV);
        refresh.put("JOBRADAR_MODE", "refresh");
        for (LiteLauncher.Service service : LiteLauncher.SERVICES) {
            assertThat(argsFor(service.name(), refresh)).contains("--spring.datasource.hikari.minimum-idle=1");
            assertThat(argsFor(service.name(), ENV)).contains("--spring.datasource.hikari.minimum-idle=0");
            // The website's start still compares the entities with the tables; the hourly job need not.
            assertThat(argsFor(service.name(), refresh)).contains("--spring.jpa.hibernate.ddl-auto=none");
            assertThat(argsFor(service.name(), ENV)).noneMatch(a -> a.contains("ddl-auto"));
        }
        assertThat(argsFor("ingestion", refresh)).contains("--jobradar.ingestion.scheduling.tick=PT2M");
    }

    @Test
    void otherServicesAreLeftAlone() {
        assertThat(argsFor("matching", ENV)).noneMatch(a -> a.startsWith("--AGENT_"));
    }

    @Test
    void everyServiceLeavesOutTheUnreadMetricsAndCapsItsRequestThreads() {
        for (LiteLauncher.Service service : LiteLauncher.SERVICES) {
            List<String> args = argsFor(service.name(), ENV);
            assertThat(args).filteredOn(a -> a.startsWith("--spring.autoconfigure.exclude="))
                    .singleElement()
                    .satisfies(a -> assertThat(a).contains(
                            "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration",
                            "org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration"));
            assertThat(args).contains("--server.tomcat.threads.max=" + LiteLauncher.TOMCAT_MAX_THREADS);
        }
    }

    @Test
    void theAlertJobsRunBeforeTheirIdleConnectionIsClosed() {
        assertThat(argsFor("notification", ENV)).contains("--jobradar.notification.jobs.dispatch-every=50s",
                "--jobradar.notification.jobs.recheck-every=50s");
        assertThat(LiteLauncher.SERVE_IDLE_TIMEOUT).isGreaterThan(java.time.Duration.ofSeconds(50));
    }

    @Test
    void theWebsiteKeepsIdleConnectionsForAMinuteAndARefreshFor20Seconds() {
        Map<String, String> refresh = new HashMap<>(ENV);
        refresh.put("JOBRADAR_MODE", "refresh");
        for (LiteLauncher.Service service : LiteLauncher.SERVICES) {
            assertThat(argsFor(service.name(), ENV))
                    .contains("--spring.datasource.hikari.minimum-idle=0", "--spring.datasource.hikari.idle-timeout=60000");
            assertThat(argsFor(service.name(), refresh)).contains("--spring.datasource.hikari.idle-timeout=20000");
        }
    }
}

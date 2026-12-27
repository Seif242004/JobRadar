package com.jobradar.lite;

import com.jobradar.agent.AgentApplication;
import com.jobradar.application.ApplicationApplication;
import com.jobradar.gateway.GatewayApplication;
import com.jobradar.gateway.ratelimit.RateLimitConfig.RateLimiters;
import com.jobradar.identity.IdentityApplication;
import com.jobradar.ingestion.IngestionApplication;
import com.jobradar.llmgateway.LlmGatewayApplication;
import com.jobradar.matching.MatchingApplication;
import com.jobradar.notification.NotificationApplication;
import com.jobradar.profile.ProfileApplication;
import com.jobradar.starter.events.LocalEventBus;
import com.jobradar.tailoring.TailoringApplication;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.web.reactive.function.server.RouterFunction;

/**
 * Runs every JobRadar Java service in one JVM, for hosts with about 512 MB of memory (Render's free web
 * service) and for the scheduled refresh job. See docs/v2/21-free-split-deploy.md.
 *
 * <p>Each service still starts as its own Spring application with its own configuration, database schema,
 * migrations and HTTP port on localhost, so its code runs unchanged. What differs from the microservice
 * deploy:
 * <ul>
 *   <li>one database with a schema per service instead of a database per service;</li>
 *   <li>events go through {@link LocalEventBus} instead of Kafka (same outbox, same idempotent consumers);</li>
 *   <li>only the gateway listens on the public port; the services listen on 127.0.0.1;</li>
 *   <li>internal secrets are derived from one root secret instead of being configured one by one.</li>
 * </ul>
 */
public final class LiteLauncher {

    private static final Logger log = LoggerFactory.getLogger(LiteLauncher.class);

    /** A service: its Spring application, name (its resources live under lite/name), port and schema. */
    /**
     * How long the website's services keep an unused database connection. It was 20 seconds, so the jobs
     * that run every 30 seconds opened a new connection each time, and each opening is a TLS handshake that
     * Supabase counts as egress. One minute keeps those connections open but still lets go soon enough that
     * the website and a refresh (about 21 connections at its peak, measured) stay under the session
     * pooler's 30.
     */
    static final Duration SERVE_IDLE_TIMEOUT = Duration.ofMinutes(1);
    /**
     * A refresh run stays at 20 seconds. It is busy for most of its life anyway, and letting go quickly keeps
     * the website and a refresh together under the session pooler's 30 connections.
     */
    static final Duration REFRESH_IDLE_TIMEOUT = Duration.ofSeconds(20);

    static Duration idleTimeout(LiteSettings.Mode mode) {
        return mode == LiteSettings.Mode.REFRESH ? REFRESH_IDLE_TIMEOUT : SERVE_IDLE_TIMEOUT;
    }

    /**
     * A refresh keeps one connection per service open until it ends: a service that worked every half minute
     * opened a new one each time, and Supabase counts each opening as egress. The website keeps none, so an
     * idle site leaves the pooler's connections to the refresh.
     */
    static int minimumIdle(LiteSettings.Mode mode) {
        return mode == LiteSettings.Mode.REFRESH ? 1 : 0;
    }

    record Service(String name, Class<?> application, int port, String schema, String clientId, boolean jpa) {
    }

    /** Start order: identity first (it signs every token), the gateway last (it opens the public port). */
    static final List<Service> SERVICES = List.of(
            new Service("identity", IdentityApplication.class, 8081, "identity", null, true),
            new Service("llm-gateway", LlmGatewayApplication.class, 8088, "llm_gateway", "llm-gateway", false),
            new Service("profile", ProfileApplication.class, 8082, "profile", "profile-service", true),
            new Service("ingestion", IngestionApplication.class, 8083, "ingestion", "ingestion-service", false),
            new Service("matching", MatchingApplication.class, 8084, "matching", "matching-service", false),
            new Service("tailoring", TailoringApplication.class, 8085, "tailoring", "tailoring-service", false),
            new Service("application", ApplicationApplication.class, 8086, "application", "application-service", true),
            new Service("notification", NotificationApplication.class, 8087, "notification", "notification-service",
                    true),
            new Service("agent", AgentApplication.class, 8089, "agent", "agent-service", true));

    static final List<String> CLIENT_IDS = List.of("profile-service", "ingestion-service", "matching-service",
            "tailoring-service", "application-service", "notification-service", "llm-gateway", "agent-service",
            "ranker-service");

    private static final String JPA_AUTOCONFIG = String.join(",",
            "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
            "org.springframework.boot.hibernate.autoconfigure.metrics.HibernateMetricsAutoConfiguration",
            "org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration");

    /** The gateway's jar is on every service's classpath here; only the gateway itself wants it. */
    private static final String GATEWAY_AUTOCONFIG = String.join(",",
            "org.springframework.cloud.gateway.config.GatewayClassPathWarningAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayResilience4JCircuitBreakerAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayNoLoadBalancerClientAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayFunctionAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayMetricsAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayRedisAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayStreamAutoConfiguration",
            "org.springframework.cloud.gateway.discovery.GatewayDiscoveryClientAutoConfiguration",
            "org.springframework.cloud.gateway.config.SimpleUrlHandlerMappingGlobalCorsAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayReactiveLoadBalancerClientAutoConfiguration",
            "org.springframework.cloud.gateway.config.LocalResponseCacheAutoConfiguration",
            "org.springframework.cloud.gateway.config.GatewayTracingAutoConfiguration");

    /** Redis is used by llm-gateway (cache) and the gateway (rate limits) only. */
    private static final String REDIS_AUTOCONFIG = String.join(",",
            "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration",
            "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration",
            "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration",
            "org.springframework.boot.data.redis.autoconfigure.health.DataRedisHealthContributorAutoConfiguration",
            "org.springframework.boot.data.redis.autoconfigure.health.DataRedisReactiveHealthContributorAutoConfiguration",
            "org.springframework.boot.data.redis.autoconfigure.observation.LettuceObservationAutoConfiguration");

    private static final String GATEWAY_REDIS =
            "org.springframework.cloud.gateway.config.GatewayRedisAutoConfiguration";

    private static final String DATABASE_AUTOCONFIG = String.join(",",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.health.DataSourceHealthContributorAutoConfiguration",
            "org.springframework.boot.jdbc.autoconfigure.metrics.DataSourcePoolMetricsAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
            "org.springframework.boot.flyway.autoconfigure.FlywayEndpointAutoConfiguration",
            "org.springframework.modulith.events.jdbc.JdbcEventPublicationAutoConfiguration",
            "org.springframework.modulith.events.config.EventPublicationAutoConfiguration",
            "org.springframework.modulith.events.config.EventExternalizationAutoConfiguration",
            JPA_AUTOCONFIG);

    /**
     * Metrics, observations, tracing and the OpenTelemetry SDK. Export is off here and nothing reads them, yet
     * each of the ten contexts still built its own registries, two OpenTelemetry worker threads and a
     * per-request timer, which a 512 MB host can't afford ten times over.
     */
    static final String OBSERVABILITY_AUTOCONFIG = String.join(",",
            "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAspectsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.MetricsEndpointAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsExportAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.export.prometheus.PrometheusMetricsExportAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.jvm.JvmMetricsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.logging.logback.LogbackMetricsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.ssl.SslMetricsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.startup.StartupTimeMetricsListenerAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.system.SystemMetricsAutoConfiguration",
            "org.springframework.boot.micrometer.metrics.autoconfigure.task.TaskExecutorMetricsAutoConfiguration",
            "org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration",
            "org.springframework.boot.micrometer.observation.autoconfigure.ScheduledTasksObservationAutoConfiguration",
            "org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration",
            "org.springframework.boot.micrometer.tracing.autoconfigure.otlp.OtlpExemplarsAutoConfiguration",
            "org.springframework.boot.micrometer.tracing.autoconfigure.prometheus.PrometheusExemplarsAutoConfiguration",
            "org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration",
            "org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingAutoConfiguration",
            "org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration",
            "org.springframework.boot.opentelemetry.autoconfigure.logging.OpenTelemetryLoggingAutoConfiguration",
            "org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingAutoConfiguration");

    /** Request threads per service; see {@link #LEAN}. */
    static final int TOMCAT_MAX_THREADS = 12;

    /** Observability extras each service carries, which a 512 MB host can't afford ten times over. */
    static final List<String> LEAN = List.of(
            "--management.endpoints.web.exposure.include=health",
            "--management.tracing.enabled=false",
            "--management.tracing.sampling.probability=0",
            "--management.defaults.metrics.export.enabled=false",
            "--management.prometheus.metrics.export.enabled=false",
            "--springdoc.api-docs.enabled=false",
            "--springdoc.swagger-ui.enabled=false",
            "--server.tomcat.threads.min-spare=1",
            // A tenth of a CPU can't use 200 threads per service; capping them caps the memory a burst of
            // requests can take. Requests beyond the cap wait in the accept queue instead.
            "--server.tomcat.threads.max=" + TOMCAT_MAX_THREADS,
            // Hibernate keeps up to 2,048 parsed queries per service by default; these services run a few dozen.
            "--spring.jpa.properties.hibernate.query.plan_cache_max_size=128",
            "--server.tomcat.accept-count=50");

    /**
     * The public port sends JSON compressed, about a sixth of its size, since the free host counts what
     * leaves it. Only the gateway: the services talk to it over localhost. PDFs and fonts are compressed
     * already, and event streams (the copilot, notifications) must not wait in a buffer.
     */
    static final List<String> COMPRESSED = List.of(
            "--server.compression.enabled=true",
            "--server.compression.mime-types=application/json,application/problem+json",
            "--server.compression.min-response-size=2KB");

    private LiteLauncher() {
    }

    /**
     * Short requests worked on at once; the rest wait their turn (BusyFilter). A tenth of a CPU finishes them no
     * faster side by side, and every one in progress holds memory that is then cleaned up more often.
     */
    static final int MAX_IN_FLIGHT = 12;

    private static final String EVENT_CONCURRENCY = "jobradar.events.local.concurrency";

    public static void main(String[] args) throws Exception {
        LiteSettings settings = LiteSettings.from(System.getenv());
        log.info("Starting JobRadar lite: {}", settings);
        long started = System.nanoTime();
        if (settings.mode() == LiteSettings.Mode.REFRESH) {
            // Counted from the very start, so a start-up that waits on the database is stopped too.
            haltAfter(REFRESH_STARTUP.plus(settings.refreshBudget()).plus(REFRESH_GRACE));
        }

        // Read once, when the bus is first used by a starting service, so it is set before any of them.
        if (System.getProperty(EVENT_CONCURRENCY) == null) {
            System.setProperty(EVENT_CONCURRENCY, Integer.toString(settings.eventConcurrency()));
        }

        StartingPage starting = settings.mode() == LiteSettings.Mode.SERVE ? StartingPage.open(settings.port()) : null;
        Database.prepare(settings);

        List<ConfigurableApplicationContext> contexts = new ArrayList<>();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> closeAll(contexts), "lite-shutdown"));
        for (Service service : SERVICES) {
            contexts.add(start(service, settings));
        }
        // Everything is subscribed: deliver the events held during startup, then keep delivering.
        LocalEventBus.get().open();

        if (settings.mode() == LiteSettings.Mode.REFRESH) {
            // Older undelivered events go out again in the background, in small turns, while the
            // sources are fetched; see CatchUp. Two minutes of the budget stay for the last of them.
            List<CatchUp.Outbox> outboxes = new ArrayList<>();
            for (int i = 0; i < SERVICES.size(); i++) {
                CatchUp.outbox(SERVICES.get(i).name(), contexts.get(i)).ifPresent(outboxes::add);
            }
            CatchUp catchUp = CatchUp.forServices(outboxes, settings.catchUpPerService(),
                    Instant.now().plus(settings.refreshBudget()).minus(Duration.ofMinutes(2))).start();
            RefreshPass pass = new RefreshPass(settings);
            int exit = pass.awaitQuiet(catchUp::finished, catchUp::again);
            pass.closeConnection();
            closeAll(contexts);
            System.exit(exit);
            return;
        }
        contexts.add(startGateway(settings, starting, new Opening(contexts)));
        log.info("JobRadar lite is up in {} s, {}", (System.nanoTime() - started) / 1_000_000_000, Memory.report());
        if (Boolean.getBoolean("jobradar.lite.exit-when-up")) {
            // Training run for the class-data archive baked into the image: start everything once, then exit.
            closeAll(contexts);
            System.exit(0);
        }
    }

    /** Time after the refresh budget for the services to shut down before the process is stopped outright. */
    static final Duration REFRESH_GRACE = Duration.ofMinutes(3);

    /** Time allowed for the services to start before the refresh budget begins. */
    static final Duration REFRESH_STARTUP = Duration.ofMinutes(5);

    /**
     * Stops the process once {@code limit} has passed, whatever it is doing. The refresh budget is checked
     * between progress reads, but a read or a service shutdown that waits on the database could still hold
     * the job until GitHub cancels it, and a cancelled job prints none of its log.
     */
    static void haltAfter(Duration limit) {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(limit.toMillis());
            } catch (InterruptedException e) {
                return;
            }
            log.error("Refresh still running {} after it started; stopping the process", limit);
            Runtime.getRuntime().halt(0);
        }, "refresh-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    static ConfigurableApplicationContext start(Service service, LiteSettings settings) {
        long t0 = System.nanoTime();
        SpringApplication app = new SpringApplication(service.application());
        app.setWebApplicationType(WebApplicationType.SERVLET);
        app.setRegisterShutdownHook(false);
        ConfigurableApplicationContext context = app.run(arguments(service, settings, System.getenv()));
        log.info("{} started in {} ms, {}", service.name(), (System.nanoTime() - t0) / 1_000_000, Memory.report());
        return context;
    }

    /** Command-line arguments outrank the environment and the service's application.yml. */
    static String[] arguments(Service service, LiteSettings settings, Map<String, String> env) {
        List<String> a = new ArrayList<>();
        a.add("--spring.config.location=classpath:/lite/" + service.name() + "/");
        a.add("--spring.main.banner-mode=off");
        a.add("--spring.jmx.enabled=false");
        a.add("--server.address=127.0.0.1");
        a.add("--server.port=" + service.port());
        // Database: this service's schema in the shared database, a tiny pool that lets go when idle.
        a.add("--spring.datasource.url=" + settings.jdbcUrlFor(service.schema()));
        a.add("--spring.datasource.username=" + settings.dbUser());
        a.add("--spring.datasource.password=" + settings.dbPassword());
        a.add("--spring.datasource.hikari.pool-name=" + service.name());
        a.add("--spring.datasource.hikari.maximum-pool-size=" + settings.poolSize());
        a.add("--spring.datasource.hikari.minimum-idle=" + minimumIdle(settings.mode()));
        // How long an idle connection is kept: see idleTimeout.
        a.add("--spring.datasource.hikari.idle-timeout=" + idleTimeout(settings.mode()).toMillis());
        a.add("--spring.datasource.hikari.connection-timeout=30000");
        // Named connections, so the refresh log can show who holds the database's connections.
        a.add("--spring.datasource.hikari.data-source-properties.ApplicationName=jobradar-"
                + settings.mode().name().toLowerCase(Locale.ROOT) + "-" + service.name());
        a.add("--spring.flyway.locations=classpath:lite/" + service.name() + "/db/migration");
        a.add("--spring.flyway.schemas=" + service.schema());
        a.add("--spring.flyway.default-schema=" + service.schema());
        a.add("--spring.flyway.create-schemas=true");
        List<String> excluded = new ArrayList<>(List.of(GATEWAY_AUTOCONFIG, OBSERVABILITY_AUTOCONFIG));
        if (!service.jpa()) {
            excluded.add(JPA_AUTOCONFIG);
        }
        if (!service.name().equals("llm-gateway")) {
            excluded.add(REDIS_AUTOCONFIG);
        }
        a.add("--spring.autoconfigure.exclude=" + String.join(",", excluded));
        // Events: in-process, opened by this launcher once every service listens.
        a.add("--jobradar.events.transport=local");
        a.add("--jobradar.events.local.auto-open=false");
        // No service sends old events again while it starts. The website's API never picks them up: when
        // it woke up during a refresh it took on that run's whole backlog at once and was killed at
        // 512 MB. The refresh job picks them up after start-up, a few at a time (CatchUp): doing it during
        // start-up marked thousands of events one by one before the next service could start. What a
        // service publishes itself it still delivers straight away.
        a.add("--spring.modulith.events.republish-outstanding-events-on-restart=false");
        if (settings.mode() == LiteSettings.Mode.REFRESH) {
            // Comparing the entities with the tables reads the description of every table, 40% of what a
            // refresh with nothing to do read, every hour. The tests and the website's own start compare them.
            a.add("--spring.jpa.hibernate.ddl-auto=none");
        }
        // A delivered event is deleted rather than kept with its payload, so the free database's
        // 500 MB is not slowly filled with history.
        a.add("--spring.modulith.events.completion-mode=delete");
        // By default the thread that sends an event waits, inside its transaction, until every listener is
        // done with it. A hundred sign-ups left 3,000 such threads waiting for the event bus and filled the
        // heap. This way it only leaves a note to mark the event delivered; a crash in between sends the
        // event again, which the idempotent consumers ignore.
        a.add("--spring.modulith.events.completion=in-interceptor");
        a.add("--spring.cloud.gateway.server.webflux.enabled=false");
        a.addAll(LEAN);
        // Internal credentials, derived rather than configured.
        if (service.clientId() != null) {
            a.add("--jobradar.internal.client-secret=" + settings.derive("client:" + service.clientId()));
        }
        switch (service.name()) {
            case "identity" -> {
                for (String clientId : CLIENT_IDS) {
                    // identity's application.yml reads PROFILE_SERVICE_CLIENT_SECRET, LLM_GATEWAY_CLIENT_SECRET, ...
                    a.add("--" + clientId.toUpperCase().replace('-', '_') + "_CLIENT_SECRET="
                            + settings.derive("client:" + clientId));
                }
                if (blank(env.get("JOBRADAR_KEY_ENCRYPTION_SECRET"))) {
                    a.add("--JOBRADAR_KEY_ENCRYPTION_SECRET=" + settings.derive("signing-key-encryption"));
                }
                if (!ownsSigningKeys(settings, env)) {
                    // The refresh job and CI checks share the database with the real site: they must not
                    // replace its signing key, or everyone signed in there loses the key behind their session.
                    a.add("--jobradar.identity.keys.owns-stored-keys=false");
                }
            }
            case "application" -> {
                if (blank(env.get("JOBRADAR_TOKEN_ENCRYPTION_SECRET"))) {
                    a.add("--JOBRADAR_TOKEN_ENCRYPTION_SECRET=" + settings.derive("token-encryption"));
                }
            }
            // No ranker-service here, so its heuristic runs in-process; with no AI key it and the
            // text similarity are the only signals, and only the heuristic knows titles and levels.
            // The website moves stored vectors to the real embedding model once an AI key is set; the
            // short refresh runs leave that to it, so the two do not spend the provider's rate limit twice.
            case "matching" -> {
                a.add("--jobradar.matching.weights.ranker=0.6");
                a.add("--jobradar.matching.embedding-refresh.enabled=" + (settings.mode() == LiteSettings.Mode.SERVE));
            }
            // The copilot asks for real models only. With no AI key it then says it has no model,
            // instead of the offline mock echoing every question back as its answer.
            case "agent" -> {
                if (blank(env.get("AGENT_LLM_PROFILE"))) {
                    a.add("--AGENT_LLM_PROFILE=assistant");
                }
                if (blank(env.get("AGENT_TASK_PROFILE"))) {
                    a.add("--AGENT_TASK_PROFILE=assistant");
                }
            }
            case "ingestion" -> {
                boolean refresh = settings.mode() == LiteSettings.Mode.REFRESH;
                a.add("--jobradar.ingestion.scheduling.enabled=" + refresh);
                if (refresh) {
                    a.add("--jobradar.ingestion.scheduling.initial-delay=PT2S");
                    // The first look starts everything that is due; the later ones, each reading all the
                    // sources again, only catch one that comes due meanwhile. Every 10 seconds was a large part
                    // of what a refresh with nothing to do read.
                    a.add("--jobradar.ingestion.scheduling.tick=PT2M");
                    a.add("--jobradar.ingestion.scheduling.jitter=0");
                    a.add("--jobradar.ingestion.scheduling.early-start=PT20M");
                    // Source runs leave one connection free for matching's reads and for publishing.
                    a.add("--jobradar.ingestion.concurrent-stores=" + Math.max(1, settings.poolSize() - 1));
                }
            }
            // Alerts go out as soon as they are written; these jobs only pick up retries, quiet hours and
            // matches still waiting for a CV. Just under SERVE_IDLE_TIMEOUT, so they reuse one connection.
            case "notification" -> {
                a.add("--jobradar.notification.jobs.dispatch-every=50s");
                a.add("--jobradar.notification.jobs.recheck-every=50s");
            }
            default -> {
            }
        }
        return a.toArray(String[]::new);
    }

    /**
     * Only the serving deployment creates and rotates the stored JWT signing keys. A refresh pass never
     * does, and JOBRADAR_OWNS_SIGNING_KEYS=false keeps a serving start-up check (CI) from doing it either.
     */
    static boolean ownsSigningKeys(LiteSettings settings, Map<String, String> env) {
        return settings.mode() == LiteSettings.Mode.SERVE
                && !"false".equalsIgnoreCase(String.valueOf(env.get("JOBRADAR_OWNS_SIGNING_KEYS")).trim());
    }

    static ConfigurableApplicationContext startGateway(LiteSettings settings, StartingPage starting,
            Opening opening) {
        long t0 = System.nanoTime();
        SpringApplication app = new SpringApplication(GatewayApplication.class);
        app.setWebApplicationType(WebApplicationType.REACTIVE);
        app.setRegisterShutdownHook(false);
        if (starting != null) {
            // Hand the public port over as late as possible: the placeholder keeps answering "starting"
            // while the gateway context builds (about 40 s on a tenth of a CPU) and closes in the lifecycle
            // phase just before the gateway's web server binds, so visitors never see a closed port.
            app.addInitializers(context -> context.getBeanFactory()
                    .registerSingleton("liteStartingPageHandOver", new StartingPageHandOver(starting)));
        }
        app.addInitializers(context -> ((GenericApplicationContext) context).registerBean("liteOpening",
                RouterFunction.class, () -> opening.route(context.getBean(RateLimiters.class),
                        context.getBean("ipKeyResolver", KeyResolver.class))));
        List<String> a = new ArrayList<>(List.of(
                "--spring.config.location=classpath:/lite/gateway/",
                "--spring.main.banner-mode=off",
                "--spring.jmx.enabled=false",
                "--server.address=0.0.0.0",
                "--server.port=" + settings.port(),
                "--spring.autoconfigure.exclude=" + DATABASE_AUTOCONFIG + "," + REDIS_AUTOCONFIG + "," + GATEWAY_REDIS,
                // One gateway and no Redis: count requests here. The auth limit is per address and wider than
                // the default (30 sign-ins at once, then 100 a minute), since a whole campus, or a host's
                // proxy, can share one; identity-service still slows down guessing at a single account.
                "--jobradar.gateway.rate-limit-store=memory",
                "--jobradar.gateway.max-in-flight=" + MAX_IN_FLIGHT,
                "--jobradar.gateway.rate-limit.auth.replenish-rate=5",
                "--jobradar.gateway.rate-limit.auth.burst-capacity=90",
                "--jobradar.events.transport=local",
                "--jobradar.events.local.auto-open=false",
                "--management.tracing.enabled=false"));
        a.addAll(COMPRESSED);
        a.addAll(LEAN);
        ConfigurableApplicationContext context = app.run(a.toArray(String[]::new));
        log.info("gateway started in {} ms on port {}, {}", (System.nanoTime() - t0) / 1_000_000, settings.port(),
                Memory.report());
        return context;
    }

    private static void closeAll(List<ConfigurableApplicationContext> contexts) {
        for (int i = contexts.size() - 1; i >= 0; i--) {
            ConfigurableApplicationContext context = contexts.get(i);
            if (context.isActive()) {
                try {
                    context.close();
                } catch (RuntimeException e) {
                    log.warn("Closing a service failed: {}", e.getMessage());
                }
            }
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** Closes the "starting" placeholder in the lifecycle phase just before the web server starts. */
    static final class StartingPageHandOver implements SmartLifecycle {

        private final StartingPage starting;
        private volatile boolean running;

        StartingPageHandOver(StartingPage starting) {
            this.starting = starting;
        }

        @Override
        public void start() {
            starting.close();
            running = true;
        }

        @Override
        public void stop() {
            running = false;
        }

        @Override
        public boolean isRunning() {
            return running;
        }

        @Override
        public int getPhase() {
            return WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE - 1;
        }
    }
}

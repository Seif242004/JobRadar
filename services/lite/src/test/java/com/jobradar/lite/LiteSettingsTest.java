package com.jobradar.lite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class LiteSettingsTest {

    @Test
    void readsASupabaseSessionPoolerUri() {
        var db = LiteSettings.parse("postgresql://postgres.abcd:s3cret@aws-0-eu-central-1.pooler.supabase.com:5432/postgres");
        assertThat(db.jdbcUrl()).isEqualTo("jdbc:postgresql://aws-0-eu-central-1.pooler.supabase.com:5432/postgres");
        assertThat(db.user()).isEqualTo("postgres.abcd");
        assertThat(db.password()).isEqualTo("s3cret");
    }

    @Test
    void decodesAnEncodedPasswordAndKeepsQueryParameters() {
        var db = LiteSettings.parse("postgres://u:p%40ss%2Fw+rd@host:6000/app?sslmode=require");
        assertThat(db.password()).isEqualTo("p@ss/w+rd");
        assertThat(db.jdbcUrl()).isEqualTo("jdbc:postgresql://host:6000/app?sslmode=require");
    }

    @Test
    void acceptsARawPasswordWithReservedCharacters() {
        var db = LiteSettings.parse("postgresql://user:a@b#c/d?e%f@db.example.com:5432/postgres");
        assertThat(db.user()).isEqualTo("user");
        assertThat(db.password()).isEqualTo("a@b#c/d?e%f");
        assertThat(db.jdbcUrl()).isEqualTo("jdbc:postgresql://db.example.com:5432/postgres");
    }

    @Test
    void defaultsTheDatabaseName() {
        assertThat(LiteSettings.parse("postgresql://u:p@host:5432").jdbcUrl()).isEqualTo("jdbc:postgresql://host:5432/postgres");
    }

    @Test
    void rejectsOtherSchemes() {
        assertThatThrownBy(() -> LiteSettings.parse("mysql://u:p@host/db")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverGoesBelowTwoConnectionsPerService() {
        var url = "postgresql://u:pw@host:5432/postgres";
        assertThat(LiteSettings.from(Map.of("DATABASE_URL", url)).poolSize()).isEqualTo(2);
        assertThat(LiteSettings.from(Map.of("DATABASE_URL", url, "LITE_DB_POOL_SIZE", "1")).poolSize()).isEqualTo(2);
        assertThat(LiteSettings.from(Map.of("DATABASE_URL", url, "LITE_DB_POOL_SIZE", "4")).poolSize()).isEqualTo(4);
    }

    @Test
    void deliversOneEventFewerAtOnceThanThePoolHasConnections() {
        var url = "postgresql://u:pw@host:5432/postgres";
        assertThat(LiteSettings.from(Map.of("DATABASE_URL", url)).eventConcurrency()).isEqualTo(1);
        assertThat(LiteSettings.from(Map.of("DATABASE_URL", url, "LITE_DB_POOL_SIZE", "4")).eventConcurrency())
                .isEqualTo(3);
    }

    @Test
    void derivesTheSameSecretsFromTheSamePassword() {
        var render = LiteSettings.from(Map.of("DATABASE_URL", "postgresql://u:pw@host:5432/postgres"));
        var actions = LiteSettings.from(Map.of("SUPABASE_DB_URL", "postgresql://u:pw@host:5432/postgres",
                "JOBRADAR_MODE", "refresh"));
        assertThat(render.derive("client:matching-service")).isEqualTo(actions.derive("client:matching-service"));
        assertThat(actions.mode()).isEqualTo(LiteSettings.Mode.REFRESH);
        assertThat(render.toString()).doesNotContain("pw");
    }

    @Test
    void putsTheServiceSchemaFirst() {
        var settings = LiteSettings.from(Map.of("DATABASE_URL", "postgresql://u:p@host:5432/postgres?sslmode=require"));
        assertThat(settings.jdbcUrlFor("llm_gateway")).isEqualTo(
                "jdbc:postgresql://host:5432/postgres?sslmode=require&currentSchema=llm_gateway,extensions,public"
                        + "&ApplicationName=jobradar-llm-gateway");
    }

    @Test
    void onlyTheServingDeploymentOwnsTheSigningKeys() {
        String url = "postgresql://u:p@db.example:5432/postgres";
        LiteSettings serve = LiteSettings.from(Map.of("DATABASE_URL", url));
        LiteSettings refresh = LiteSettings.from(Map.of("DATABASE_URL", url, "JOBRADAR_MODE", "refresh"));
        assertThat(LiteLauncher.ownsSigningKeys(serve, Map.of())).isTrue();
        assertThat(LiteLauncher.ownsSigningKeys(refresh, Map.of())).isFalse();
        assertThat(LiteLauncher.ownsSigningKeys(serve, Map.of("JOBRADAR_OWNS_SIGNING_KEYS", "false"))).isFalse();
    }
}

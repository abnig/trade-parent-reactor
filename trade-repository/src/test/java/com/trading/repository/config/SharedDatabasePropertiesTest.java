package com.trading.repository.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** Resolves the real shared profile files without starting an application or connecting to a DB. */
class SharedDatabasePropertiesTest {
    @Test
    void noExplicitProfileUsesTheSharedDevDatabase() {
        StandardEnvironment environment = environment(Map.of());

        assertThat(environment.getDefaultProfiles()).containsExactly("dev");
        assertThat(environment.getRequiredProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://localhost:5432/postgresd?currentSchema=public");
        assertThat(environment.getRequiredProperty("spring.datasource.username")).isEqualTo("synthetic-user");
        assertThat(environment.getRequiredProperty("spring.datasource.password")).isEqualTo("synthetic-password");
        assertThat(environment.getRequiredProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("none");
        assertThat(environment.getRequiredProperty("spring.flyway.enabled", Boolean.class)).isFalse();
        assertThat(environment.getRequiredProperty("spring.sql.init.mode")).isEqualTo("never");
    }

    @Test
    void explicitDevProfileUsesTheSharedDevDatabase() {
        StandardEnvironment environment = environment(Map.of("spring.profiles.active", "dev"));

        assertThat(environment.getRequiredProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://localhost:5432/postgresd?currentSchema=public");
    }

    @Test
    void prodProfileUsesTheSharedProductionDatabase() {
        StandardEnvironment environment = environment(Map.of("spring.profiles.active", "prod"));

        assertThat(environment.getRequiredProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://localhost:5432/postgresp?currentSchema=public");
    }

    @Test
    void standardDatasourceOverridesTakePrecedenceOverSharedDefaults() {
        StandardEnvironment environment = environment(Map.of(
                "spring.profiles.active", "prod",
                "spring.datasource.url", "jdbc:postgresql://example.invalid/custom",
                "spring.datasource.username", "override-user",
                "spring.datasource.password", "override-password"));

        assertThat(environment.getRequiredProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://example.invalid/custom");
        assertThat(environment.getRequiredProperty("spring.datasource.username")).isEqualTo("override-user");
        assertThat(environment.getRequiredProperty("spring.datasource.password")).isEqualTo("override-password");
    }

    @Test
    void credentialsHaveNoBuiltInFallback() {
        StandardEnvironment environment = environment(Map.of());
        environment.getPropertySources().remove("syntheticCredentials");

        assertThatThrownBy(() -> environment.getRequiredProperty("spring.datasource.username"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> environment.getRequiredProperty("spring.datasource.password"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private StandardEnvironment environment(Map<String, Object> overrides) {
        StandardEnvironment environment = new StandardEnvironment();
        // Keep the developer's environment and Maven-selected profile out of these cases.
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addLast(new MapPropertySource("syntheticCredentials", Map.of(
                "DB_USERNAME", "synthetic-user", "DB_PASSWORD", "synthetic-password")));
        Map<String, Object> configuration = new HashMap<>();
        configuration.put("spring.config.location", "optional:classpath:/database-test-empty/");
        configuration.put("spring.config.import", "classpath:db/application.properties");
        configuration.putAll(overrides);
        environment.getPropertySources().addFirst(new MapPropertySource("testOverrides", configuration));
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        return environment;
    }
}

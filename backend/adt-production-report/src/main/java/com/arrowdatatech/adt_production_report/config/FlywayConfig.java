package com.arrowdatatech.adt_production_report.config;

import org.flywaydb.core.api.FlywayException;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration
public class FlywayConfig {

    private static final Set<String> DEFERRED_VERSIONS = Set.of("90", "91", "92", "93", "94");

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy() {
        return flyway -> {
            for (var migration : flyway.info().all()) {
                String state = migration.getState().name();
                if ((state.startsWith("MISSING") || state.startsWith("FUTURE"))
                        && (!state.equals("MISSING_SUCCESS") && !state.equals("FUTURE_SUCCESS")
                        || migration.getVersion() == null
                        || !DEFERRED_VERSIONS.contains(migration.getVersion().toString()))) {
                    throw new FlywayException("Unexpected deferred migration in history: " + migration.getVersion());
                }
            }
            flyway.migrate();
        };
    }
}

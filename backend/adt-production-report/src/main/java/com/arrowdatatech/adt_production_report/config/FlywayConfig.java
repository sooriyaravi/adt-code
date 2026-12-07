package com.arrowdatatech.adt_production_report.config;

import org.flywaydb.core.api.FlywayException;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration
public class FlywayConfig {

    private static final Set<String> DEFERRED_VERSIONS = Set.of("90", "91", "92");

    @Bean
    public FlywayMigrationStrategy flywayMigrationStrategy() {
        return flyway -> {
            for (var migration : flyway.info().all()) {
                if (migration.getState().name().startsWith("MISSING")
                        && (migration.getVersion() == null
                        || !DEFERRED_VERSIONS.contains(migration.getVersion().toString()))) {
                    throw new FlywayException("Unexpected missing migration: " + migration.getVersion());
                }
            }
            flyway.migrate();
        };
    }
}

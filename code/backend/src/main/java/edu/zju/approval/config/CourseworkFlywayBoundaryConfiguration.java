package edu.zju.approval.config;

import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.util.Arrays;

@Configuration(proxyBeanMethods = false)
public class CourseworkFlywayBoundaryConfiguration {
    static final MigrationVersion COURSEWORK_TARGET = MigrationVersion.fromVersion("12");
    static final String COURSEWORK_LOCATION = "classpath:db/migration";
    static final String DEFERRED_V9_RESOURCE = "db/migration/V9__add_organization_management.sql";

    @Bean
    FlywayMigrationStrategy courseworkFlywayMigrationStrategy() {
        return flyway -> {
            validateCourseworkBoundary(flyway);
            flyway.migrate();
        };
    }

    static void validateCourseworkBoundary(org.flywaydb.core.Flyway flyway) {
        rejectDeferredV9OnClasspath();
        var configuration = flyway.getConfiguration();
        if (!COURSEWORK_TARGET.equals(configuration.getTarget())) {
            throw new IllegalStateException(
                    "Flyway target must remain at the formal coursework set V1-V8 plus V10-V12; deferred V9 is forbidden.");
        }
        String[] locations = Arrays.stream(configuration.getLocations())
                .map(Location::getDescriptor)
                .toArray(String[]::new);
        if (locations.length != 1 || !COURSEWORK_LOCATION.equals(locations[0])) {
            throw new IllegalStateException("Flyway location must remain at the coursework migration location.");
        }
    }

    private static void rejectDeferredV9OnClasspath() {
        try {
            if (CourseworkFlywayBoundaryConfiguration.class.getClassLoader()
                    .getResources(DEFERRED_V9_RESOURCE).hasMoreElements()) {
                throw new IllegalStateException("Deferred V9 must not enter the coursework runtime classpath.");
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot verify the coursework Migration classpath.", exception);
        }
    }
}

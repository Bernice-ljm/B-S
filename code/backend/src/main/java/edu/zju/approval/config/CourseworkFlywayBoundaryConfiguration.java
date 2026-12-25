package edu.zju.approval.config;

import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;

@Configuration(proxyBeanMethods = false)
public class CourseworkFlywayBoundaryConfiguration {
    static final MigrationVersion COURSEWORK_TARGET = MigrationVersion.fromVersion("12");
    static final String COURSEWORK_LOCATION = "classpath:db/migration";

    @Bean
    FlywayMigrationStrategy courseworkFlywayMigrationStrategy() {
        return flyway -> {
            validateCourseworkBoundary(flyway);
            flyway.migrate();
        };
    }

    static void validateCourseworkBoundary(org.flywaydb.core.Flyway flyway) {
        var configuration = flyway.getConfiguration();
        if (!COURSEWORK_TARGET.equals(configuration.getTarget())) {
            throw new IllegalStateException(
                    "Flyway target must be " + COURSEWORK_TARGET + ".");
        }
        String[] locations = Arrays.stream(configuration.getLocations())
                .map(Location::getDescriptor)
                .toArray(String[]::new);
        if (locations.length != 1 || !COURSEWORK_LOCATION.equals(locations[0])) {
            throw new IllegalStateException("Flyway location must remain at the coursework migration location.");
        }
    }
}

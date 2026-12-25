package edu.zju.approval.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CourseworkFlywayBoundaryConfigurationTests {
    @Test
    void acceptsTheCourseworkTargetAndLocation() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:mysql://127.0.0.1:1/not_connected", "unused", "unused")
                .locations(CourseworkFlywayBoundaryConfiguration.COURSEWORK_LOCATION)
                .target("12")
                .load();

        assertThatCode(() -> CourseworkFlywayBoundaryConfiguration.validateCourseworkBoundary(flyway))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsMissingVersionAsTargetBeforeMigration() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:mysql://127.0.0.1:1/not_connected", "unused", "unused")
                .locations(CourseworkFlywayBoundaryConfiguration.COURSEWORK_LOCATION)
                .target("9")
                .load();

        assertThatThrownBy(() -> CourseworkFlywayBoundaryConfiguration.validateCourseworkBoundary(flyway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("target");
    }

    @Test
    void rejectsOldV8TargetBeforeMigration() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:mysql://127.0.0.1:1/not_connected", "unused", "unused")
                .locations(CourseworkFlywayBoundaryConfiguration.COURSEWORK_LOCATION)
                .target("8")
                .load();

        assertThatThrownBy(() -> CourseworkFlywayBoundaryConfiguration.validateCourseworkBoundary(flyway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("target");
    }

    @Test
    void rejectsFutureTargetBeforeMigration() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:mysql://127.0.0.1:1/not_connected", "unused", "unused")
                .locations(CourseworkFlywayBoundaryConfiguration.COURSEWORK_LOCATION)
                .target("13")
                .load();

        assertThatThrownBy(() -> CourseworkFlywayBoundaryConfiguration.validateCourseworkBoundary(flyway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("target");
    }

    @Test
    void rejectsAnOverriddenLocationBeforeMigration() {
        Flyway flyway = Flyway.configure()
                .dataSource("jdbc:mysql://127.0.0.1:1/not_connected", "unused", "unused")
                .locations("classpath:db/other")
                .target("12")
                .load();

        assertThatThrownBy(() -> CourseworkFlywayBoundaryConfiguration.validateCourseworkBoundary(flyway))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("location");
    }
}

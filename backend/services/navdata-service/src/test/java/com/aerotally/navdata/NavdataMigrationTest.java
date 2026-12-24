package com.aerotally.navdata;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

class NavdataMigrationTest {

    @Test
    void schemaOnlyMigrationDoesNotSeedSampleNavdata() throws Exception {
        String url = "jdbc:h2:mem:navdata-schema-only-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DB_CLOSE_DELAY=-1;DEFAULT_NULL_ORDERING=HIGH";
        Flyway flyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration-h2")
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(2);

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement();
             ResultSet airports = statement.executeQuery("SELECT COUNT(*) FROM airport")) {
            assertThat(airports.next()).isTrue();
            assertThat(airports.getInt(1)).isZero();
        }
    }

    @Test
    void memoryMigrationsSeedExpectedSampleReferenceData() throws Exception {
        String url = "jdbc:h2:mem:navdata-migration-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DB_CLOSE_DELAY=-1;DEFAULT_NULL_ORDERING=HIGH";
        Flyway flyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration-h2", "classpath:db/demo-migration-h2")
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(3);

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            assertCount(statement, "SELECT COUNT(*) FROM airport", 35);
            assertCount(statement, "SELECT COUNT(*) FROM runway", 52);
            assertCount(statement, "SELECT COUNT(*) FROM waypoint", 300);
            assertCount(statement, "SELECT COUNT(*) FROM airway", 80);
            assertCount(statement, "SELECT COUNT(*) FROM airway_segment", 318);
            assertCount(statement, "SELECT COUNT(*) FROM aircraft_type", 5);
            assertCount(statement, "SELECT COUNT(*) FROM fuel_policy", 3);
            assertCount(statement, "SELECT COUNT(*) FROM navdata_cycle WHERE status = 'ACTIVE'", 1);
            assertCount(statement, "SELECT airport_count FROM navdata_cycle WHERE status = 'ACTIVE'", 35);
            assertCount(statement, "SELECT airway_count FROM navdata_cycle WHERE status = 'ACTIVE'", 80);
            assertCount(statement, "SELECT waypoint_count FROM navdata_cycle WHERE status = 'ACTIVE'", 300);
            assertCount(statement, "SELECT COUNT(*) FROM airac_import_job", 0);
            assertCount(statement, """
                    SELECT COUNT(*)
                    FROM airway_segment s
                    JOIN airway a ON a.id = s.airway_id
                    WHERE a.designator = 'A593' AND s.from_ident = 'ZSPD' AND s.to_ident = 'PUD'
                    """, 1);
        }
    }

    private static void assertCount(Statement statement, String sql, int expected) throws Exception {
        try (ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt(1)).as(sql).isEqualTo(expected);
        }
    }
}

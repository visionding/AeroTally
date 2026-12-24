package com.aerotally.iam;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

class H2MigrationTest {

    @Test
    void schemaOnlyMigrationLocationDoesNotSeedDemoAccounts() throws Exception {
        String url = "jdbc:h2:mem:iam-schema-only-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DB_CLOSE_DELAY=-1;DEFAULT_NULL_ORDERING=HIGH";
        Flyway flyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration-h2")
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(10);

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement();
             ResultSet accounts = statement.executeQuery("SELECT COUNT(*) FROM user_account")) {
            assertThat(accounts.next()).isTrue();
            assertThat(accounts.getInt(1)).isZero();
        }
    }

    @Test
    void memoryProfileMigrationsApplyAndSeedDemoAccounts() throws Exception {
        String url = "jdbc:h2:mem:iam-migration-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DB_CLOSE_DELAY=-1;DEFAULT_NULL_ORDERING=HIGH";
        Flyway flyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration-h2", "classpath:db/demo-migration-h2")
                .load();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(12);

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            try (ResultSet accounts = statement.executeQuery("SELECT COUNT(*) FROM user_account")) {
                assertThat(accounts.next()).isTrue();
                assertThat(accounts.getInt(1)).isEqualTo(5);
            }
            try (ResultSet memberships = statement.executeQuery("SELECT COUNT(*) FROM tenant_member")) {
                assertThat(memberships.next()).isTrue();
                assertThat(memberships.getInt(1)).isEqualTo(5);
            }
            try (ResultSet features = statement.executeQuery(
                    "SELECT features FROM subscription_plan WHERE code = 'starter'")) {
                assertThat(features.next()).isTrue();
                assertThat(features.getString(1)).contains("\"baselineData\"");
            }
            try (ResultSet adminRolePermissions = statement.executeQuery("""
                    SELECT COUNT(*)
                    FROM role_permission rp
                    JOIN role r ON r.id = rp.role_id
                    WHERE r.code = 'TENANT_ADMIN'
                    """)) {
                assertThat(adminRolePermissions.next()).isTrue();
                assertThat(adminRolePermissions.getInt(1)).isEqualTo(13);
            }
            try (ResultSet platformRolePermissions = statement.executeQuery("""
                    SELECT COUNT(*)
                    FROM role_permission rp
                    JOIN role r ON r.id = rp.role_id
                    WHERE r.code = 'PLATFORM_ADMIN' AND rp.permission_id IN (
                        SELECT id FROM permission WHERE code = 'navdata:read'
                    )
                    """)) {
                assertThat(platformRolePermissions.next()).isTrue();
                assertThat(platformRolePermissions.getInt(1)).isEqualTo(1);
            }
        }
    }
}

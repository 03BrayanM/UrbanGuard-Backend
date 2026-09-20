package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class V3MigrationSafetyTests {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Test
    void v3AbortsWhenExistingMembershipHasNoRole() throws Exception {
        String schema = "v3_zero_role";
        Flyway flyway = migrateThroughV2(schema);
        insertMembership(schema, false, false);

        assertThatThrownBy(flyway::migrate)
                .hasStackTraceContaining("V3 requires exactly one existing role for every membership");
    }

    @Test
    void v3AbortsWhenExistingMembershipHasMultipleRoles() throws Exception {
        String schema = "v3_multiple_roles";
        Flyway flyway = migrateThroughV2(schema);
        insertMembership(schema, true, true);

        assertThatThrownBy(flyway::migrate)
                .hasStackTraceContaining("V3 requires exactly one existing role for every membership");
    }

    @Test
    void v3AcceptsSingleRoleButRefusesToInventExistingComplexCapacity() throws Exception {
        String schema = "v3_missing_capacity";
        Flyway flyway = migrateThroughV2(schema);
        insertMembership(schema, true, false);

        assertThatThrownBy(flyway::migrate)
                .hasStackTraceContaining("V3 cannot infer number_of_units for an existing residential complex");
    }

    private Flyway migrateThroughV2(String schema) {
        Flyway throughV2 = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .createSchemas(true)
                .target(MigrationVersion.fromVersion("2"))
                .load();
        throughV2.migrate();
        return Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas(schema)
                .defaultSchema(schema)
                .load();
    }

    private void insertMembership(String schema, boolean firstRole, boolean secondRole) throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("SET search_path TO " + schema);
            statement.execute("INSERT INTO residential_complexes(id,name,address,city) VALUES ('"
                    + complexId + "','Conjunto','Calle 1','Popayán')");
            statement.execute("INSERT INTO memberships(id,user_id,complex_id) VALUES ('"
                    + membershipId + "','" + UUID.randomUUID() + "','" + complexId + "')");
            if (firstRole) {
                statement.execute("INSERT INTO membership_roles(membership_id,role) VALUES ('"
                        + membershipId + "','ADMIN')");
            }
            if (secondRole) {
                statement.execute("INSERT INTO membership_roles(membership_id,role) VALUES ('"
                        + membershipId + "','GUARD')");
            }
        }
    }
}

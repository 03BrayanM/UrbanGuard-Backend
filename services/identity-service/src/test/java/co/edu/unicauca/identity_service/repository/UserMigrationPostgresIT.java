package co.edu.unicauca.identity_service.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Valida V1 → V3 sobre PostgreSQL 17 sin tocar ninguna base de desarrollo. */
@Testcontainers
class UserMigrationPostgresIT {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Test
    void conservaUsuariosLegacyYAplicaRestricciones() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target("1")
                .load()
                .migrate();

        long legacyId;
        try (Connection connection = connect();
             PreparedStatement insert = connection.prepareStatement(
                     "INSERT INTO users (user_id, email, nombres, apellidos, telefono, activo, created_at, updated_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                     Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, "auth0|existing");
            insert.setString(2, "existing@example.com");
            insert.setString(3, "Ana");
            insert.setString(4, "Pérez");
            insert.setString(5, "+57300");
            insert.setBoolean(6, false);
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                assertThat(keys.next()).isTrue();
                legacyId = keys.getLong(1);
            }
        }

        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        UUID uuid;
        try (Connection connection = connect();
             PreparedStatement query = connection.prepareStatement(
                     "SELECT id, public_id, user_id, email, nombres, apellidos, telefono, activo, "
                             + "profile_photo_asset_id, profile_photo_public_id, profile_photo_format, "
                             + "profile_photo_revision "
                             + "FROM users WHERE user_id = ?")) {
            query.setString(1, "auth0|existing");
            try (ResultSet row = query.executeQuery()) {
                assertThat(row.next()).isTrue();
                assertThat(row.getLong("id")).isEqualTo(legacyId);
                uuid = row.getObject("public_id", UUID.class);
                assertThat(uuid).isNotNull();
                assertThat(row.getString("user_id")).isEqualTo("auth0|existing");
                assertThat(row.getString("email")).isEqualTo("existing@example.com");
                assertThat(row.getString("nombres")).isEqualTo("Ana");
                assertThat(row.getString("apellidos")).isEqualTo("Pérez");
                assertThat(row.getString("telefono")).isEqualTo("+57300");
                assertThat(row.getBoolean("activo")).isFalse();
                assertThat(row.getString("profile_photo_asset_id")).isNull();
                assertThat(row.getString("profile_photo_public_id")).isNull();
                assertThat(row.getString("profile_photo_format")).isNull();
                assertThat(row.getLong("profile_photo_revision")).isZero();
            }
        }

        try (Connection connection = connect()) {
            assertThat(insertMinimal(connection, "auth0|new", UUID.randomUUID())).isEqualTo(1);
            assertThat(sqlState(() -> insertMinimal(connection, "auth0|existing", UUID.randomUUID())))
                    .isEqualTo("23505");
            assertThat(sqlState(() -> insertMinimal(connection, "auth0|other", uuid)))
                    .isEqualTo("23505");
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private int insertMinimal(Connection connection, String subject, UUID uuid) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO users (user_id, public_id, email, activo, created_at, updated_at) "
                        + "VALUES (?, ?, NULL, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            insert.setString(1, subject);
            insert.setObject(2, uuid);
            return insert.executeUpdate();
        }
    }

    private String sqlState(SqlOperation operation) {
        return assertThrows(SQLException.class, operation::run).getSQLState();
    }

    @FunctionalInterface
    private interface SqlOperation {
        void run() throws SQLException;
    }
}

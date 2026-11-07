package co.edu.unicauca.notification_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class BootstrapPostgresTests {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container
    static final GenericContainer<?> RABBIT = new GenericContainer<>(DockerImageName.parse("rabbitmq:4-alpine"))
        .withExposedPorts(5672)
        .withEnv("RABBITMQ_DEFAULT_USER", "test-user")
        .withEnv("RABBITMQ_DEFAULT_PASS", "test-password");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("NOTIFICATION_DB_URL", POSTGRES::getJdbcUrl);
        registry.add("NOTIFICATION_DB_USER", POSTGRES::getUsername);
        registry.add("NOTIFICATION_DB_PASSWORD", POSTGRES::getPassword);
        registry.add("AUTH0_ISSUER_URI", () -> "https://issuer.test/");
        registry.add("AUTH0_AUDIENCE", () -> "urbanguard-test");
        registry.add("RABBITMQ_HOST", RABBIT::getHost);
        registry.add("RABBITMQ_PORT", () -> RABBIT.getMappedPort(5672));
        registry.add("RABBITMQ_USERNAME", () -> "test-user");
        registry.add("RABBITMQ_PASSWORD", () -> "test-password");
        registry.add("app.firebase.enabled", () -> "false");
    }

    @MockitoBean
    JwtDecoder jwtDecoder;
    @MockitoBean
    co.edu.unicauca.notification_service.push.PushSender pushSender;
    @Autowired
    DataSource dataSource;
    @Autowired
    Flyway flyway;
    @Autowired
    CachingConnectionFactory rabbitConnectionFactory;
    @Autowired
    MockMvc mvc;

    @Test
    void usesOwnPostgresDatabaseAndFlywayWithoutDomainMigrations() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getCatalog()).isEqualTo(POSTGRES.getDatabaseName());
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
        }
        assertThat(flyway.info().applied())
            .extracting(migration -> migration.getVersion().getVersion())
            .containsExactly("1", "2", "3", "4", "5");
    }

    /**
     * V4 y V5 habilitan los canales {@code pqrs} y {@code packages} en el CHECK de
     * la bandeja. Se comprueba con un INSERT real: el contrato de Java
     * ({@code EventContract.CHANNELS}) y la restricción de la base tienen que
     * aceptar el mismo conjunto.
     */
    @Test
    void acceptsPqrsAndPackagesChannelsAndStillRejectsUnknownChannels() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            assertThatCode(() -> insertInboxRow(connection, "pqrs")).doesNotThrowAnyException();
            assertThatCode(() -> insertInboxRow(connection, "packages")).doesNotThrowAnyException();
            assertThatThrownBy(() -> insertInboxRow(connection, "sms"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("chk_inbox_notifications_channel");
        }
    }

    private static void insertInboxRow(Connection connection, String channel) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO inbox_notifications
                    (id, event_id, complex_id, user_id, title, body, channel, priority, created_at)
                VALUES (?, ?, ?, ?, 'titulo', 'cuerpo', ?, 'HIGH', now())""")) {
            statement.setObject(1, UUID.randomUUID());
            statement.setObject(2, UUID.randomUUID());
            statement.setObject(3, UUID.randomUUID());
            statement.setObject(4, UUID.randomUUID());
            statement.setString(5, channel);
            statement.executeUpdate();
        }
    }

    @Test
    void exposesHealthAndBindsRabbitConfiguration() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        assertThat(rabbitConnectionFactory.getHost()).isEqualTo(RABBIT.getHost());
        assertThat(rabbitConnectionFactory.getUsername()).isEqualTo("test-user");
        try (var connection = rabbitConnectionFactory.createConnection()) {
            assertThat(connection.isOpen()).isTrue();
        }
    }
}

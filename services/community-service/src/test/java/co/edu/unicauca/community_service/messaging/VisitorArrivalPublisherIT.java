package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;

import co.edu.unicauca.community_service.service.CommunityEventOutboxPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Publicación real contra el broker: el mensaje llega al exchange con la
 * routing key y el cuerpo cumple el contrato de notifications.queue.
 */
@Testcontainers
@SpringBootTest
@ActiveProfiles("prototype")
class VisitorArrivalPublisherIT {
    private static final String TEST_KEY = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");
    @Container
    static final GenericContainer<?> rabbit = new GenericContainer<>(DockerImageName.parse("rabbitmq:4-alpine"))
            .withExposedPorts(5672)
            .withEnv("RABBITMQ_DEFAULT_USER", "test-user")
            .withEnv("RABBITMQ_DEFAULT_PASS", "test-password");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("AUTH0_ISSUER_URI", () -> "https://issuer.test/");
        registry.add("AUTH0_AUDIENCE", () -> "urbanguard-test");
        registry.add("IDENTITY_SERVICE_BASE_URL", () -> "http://identity.test");
        registry.add("JOIN_CODE_HMAC_SECRET", () -> TEST_KEY);
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY", () -> TEST_KEY);
        registry.add("VISITOR_TOKEN_ENCRYPTION_KEY_VERSION", () -> "1");
        registry.add("RABBITMQ_HOST", rabbit::getHost);
        registry.add("RABBITMQ_PORT", () -> rabbit.getMappedPort(5672));
        registry.add("RABBITMQ_USERNAME", () -> "test-user");
        registry.add("RABBITMQ_PASSWORD", () -> "test-password");
    }

    @Autowired VisitorArrivalPublisher publisher;
    @Autowired CommunityEventOutboxPublisher outboxPublisher;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired RabbitAdmin rabbitAdmin;
    @Autowired TopicExchange domainEventsExchange;
    @Autowired ObjectMapper mapper;

    @Test
    void arrivalReachesExchangeWithContractBody() throws Exception {
        String queue = "test-arrivals-" + UUID.randomUUID();
        rabbitAdmin.declareQueue(new Queue(queue, false, true, true));
        rabbitAdmin.declareBinding(BindingBuilder.bind(new Queue(queue)).to(domainEventsExchange).with("security.#"));
        UUID complex = UUID.randomUUID();
        UUID invitation = UUID.randomUUID();
        UUID creator = UUID.randomUUID();

        publisher.publishArrival(complex, invitation, creator, "Ana", 3);
        outboxPublisher.publishPending();

        Object received = rabbitTemplate.receiveAndConvert(queue, Duration.ofSeconds(15).toMillis());
        assertThat(received).isNotNull();
        JsonNode root = mapper.readTree(received.toString());
        assertThat(root.get("eventType").asString()).isEqualTo("security.visitor.arrived");
        assertThat(UUID.fromString(root.get("eventId").asString())).isNotNull();
        assertThat(root.get("conjuntoId").asString()).isEqualTo(complex.toString());
        assertThat(root.get("audience").get("type").asString()).isEqualTo("USER");
        assertThat(root.get("audience").get("userIds").get(0).asString()).isEqualTo(creator.toString());
        assertThat(root.get("notification").get("channel").asString()).isEqualTo("visitors");
        assertThat(root.get("notification").get("priority").asString()).isEqualTo("HIGH");
        assertThat(root.get("notification").get("title").asString()).isNotBlank();
        assertThat(root.get("notification").get("body").asString()).contains("Ana");
        assertThat(root.get("data").get("deepLink").asString())
                .isEqualTo("urbanguard://visitors/" + invitation);
    }

    @Test
    void singleGuestOmitsCompanionsSuffix() throws Exception {
        String queue = "test-arrivals-" + UUID.randomUUID();
        rabbitAdmin.declareQueue(new Queue(queue, false, true, true));
        rabbitAdmin.declareBinding(BindingBuilder.bind(new Queue(queue)).to(domainEventsExchange).with("security.#"));

        publisher.publishArrival(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Luis", 1);
        outboxPublisher.publishPending();

        Object received = rabbitTemplate.receiveAndConvert(queue, Duration.ofSeconds(15).toMillis());
        assertThat(received).isNotNull();
        JsonNode root = mapper.readTree(received.toString());
        assertThat(root.get("notification").get("body").asString()).isEqualTo("Luis ha ingresado al conjunto");
    }
}

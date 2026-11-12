package co.edu.unicauca.notification_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.entity.InboxNotification;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import co.edu.unicauca.notification_service.push.PushSender;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.repository.InboxNotificationRepository;
import co.edu.unicauca.notification_service.repository.NotificationDeliveryRepository;
import co.edu.unicauca.notification_service.repository.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Flujo completo con broker real: publica en el exchange y verifica la BD con
 * el sender simulado. Firebase y los servicios vecinos nunca se tocan.
 */
@Testcontainers
@SpringBootTest
class NotificationFlowPostgresIT {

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
		registry.add("app.rabbit.retry-max-attempts", () -> "2");
		registry.add("app.rabbit.retry-initial-interval", () -> "100ms");
	}

	@MockitoBean
	PushSender sender;
	@Autowired
	RabbitTemplate rabbit;
	@Autowired
	DeviceTokenRepository tokens;
	@Autowired
	NotificationDeliveryRepository deliveries;
	@Autowired
	ProcessedEventRepository processed;
	@Autowired
	InboxNotificationRepository inbox;
	@Value("${app.rabbit.exchange}")
	String exchange;
	@Value("${app.rabbit.dead-letter-queue}")
	String dlq;

	@Test
	void roleEventReachesOnlyTokensOfConjuntoAndRole() {
		UUID conjunto = UUID.randomUUID();
		UUID otro = UUID.randomUUID();
		DeviceToken guard = tokens.save(DeviceToken.register(UUID.randomUUID(), conjunto, "GUARD", "fcm-guard", null));
		DeviceToken resident = tokens.save(DeviceToken.register(UUID.randomUUID(), conjunto, "RESIDENT", "fcm-res", null));
		DeviceToken ajeno = tokens.save(DeviceToken.register(UUID.randomUUID(), otro, "GUARD", "fcm-ajeno", null));
		when(sender.sendBatch(any(), any())).thenAnswer(call -> ((List<PushSender.PushTarget>) call.getArgument(0))
				.stream().map(t -> new PushSender.PushOutcome(t.tokenId(), NotificationDelivery.SENT, "m-1", null))
				.toList());
		UUID eventId = UUID.randomUUID();

		rabbit.convertAndSend(exchange, "security.visitor.arrived", event(conjunto, eventId,
				"{\"type\":\"ROLE\",\"role\":\"GUARD\"}"));

		assertThat(awaitDeliveries(1)).isTrue();
		List<NotificationDelivery> saved = deliveries.findAll();
		assertThat(saved).hasSize(1);
		assertThat(saved.get(0).getTokenId()).isEqualTo(guard.getId());
		assertThat(processed.existsById(eventId)).isTrue();
		assertThat(resident.isActive()).isTrue();
		assertThat(ajeno.isActive()).isTrue();
	}

	@Test
	void newPqrsEventNotifiesAdminsAndPersistsRoleInboxEntry() {
		UUID conjunto = UUID.randomUUID();
		UUID otro = UUID.randomUUID();
		UUID pqrsId = UUID.randomUUID();
		UUID eventId = UUID.randomUUID();
		DeviceToken admin = tokens.save(DeviceToken.register(UUID.randomUUID(), conjunto, "ADMIN", "fcm-admin-pqrs", null));
		tokens.save(DeviceToken.register(UUID.randomUUID(), conjunto, "RESIDENT", "fcm-res-pqrs", null));
		tokens.save(DeviceToken.register(UUID.randomUUID(), otro, "ADMIN", "fcm-admin-otro", null));
		when(sender.sendBatch(any(), any())).thenAnswer(call -> ((List<PushSender.PushTarget>) call.getArgument(0))
				.stream().map(t -> new PushSender.PushOutcome(t.tokenId(), NotificationDelivery.SENT, "m-pqrs", null))
				.toList());
		String payload = """
				{"eventId":"%s","eventType":"community.pqrs.created","occurredAt":"2026-11-01T15:04:05Z",
				"conjuntoId":"%s","audience":{"type":"ROLE","role":"ADMIN"},
				"notification":{"title":"Nueva PQRS recibida","body":"Hay una nueva solicitud por revisar.",
				"channel":"pqrs","priority":"HIGH"},
				"data":{"deepLink":"urbanguard://pqrs/admin/%s","pqrsId":"%s"}}"""
				.formatted(eventId, conjunto, pqrsId, pqrsId);

		rabbit.convertAndSend(exchange, "community.pqrs.created", payload);

		assertThat(await(() -> processed.existsById(eventId))).isTrue();
		List<NotificationDelivery> eventDeliveries = deliveries.findAll().stream()
				.filter(delivery -> eventId.equals(delivery.getEventId())).toList();
		assertThat(eventDeliveries).hasSize(1);
		assertThat(eventDeliveries.getFirst().getTokenId()).isEqualTo(admin.getId());

		List<InboxNotification> eventInbox = inbox.findAll().stream()
				.filter(notification -> eventId.equals(notification.getEventId())).toList();
		assertThat(eventInbox).hasSize(1);
		assertThat(eventInbox.getFirst().getComplexId()).isEqualTo(conjunto);
		assertThat(eventInbox.getFirst().getRole()).isEqualTo("ADMIN");
		assertThat(eventInbox.getFirst().getChannel()).isEqualTo("pqrs");
		assertThat(eventInbox.getFirst().getDeepLink()).isEqualTo("urbanguard://pqrs/admin/" + pqrsId);
		ArgumentCaptor<PushSender.PushContent> content = ArgumentCaptor.forClass(PushSender.PushContent.class);
		verify(sender).sendBatch(any(), content.capture());
		assertThat(content.getValue().channel()).isEqualTo("pqrs");
		assertThat(content.getValue().title()).isEqualTo("Nueva PQRS recibida");
	}

	@Test
	void invalidMessageGoesToDlqWithoutDeliveries() {
		long before = deliveries.count();

		rabbit.convertAndSend(exchange, "security.visitor.arrived", "{ no es json");

		assertThat(awaitDlq(1)).isTrue();
		assertThat(deliveries.count()).isEqualTo(before);
	}

	@Test
	void duplicatedEventIsProcessedOnce() {
		UUID conjunto = UUID.randomUUID();
		DeviceToken guard = tokens.save(DeviceToken.register(UUID.randomUUID(), conjunto, "GUARD", "fcm-dup", null));
		when(sender.sendBatch(any(), any())).thenAnswer(call -> ((List<PushSender.PushTarget>) call.getArgument(0))
				.stream().map(t -> new PushSender.PushOutcome(t.tokenId(), NotificationDelivery.SENT, "m-1", null))
				.toList());
		UUID eventId = UUID.randomUUID();
		String payload = event(conjunto, eventId, "{\"type\":\"ROLE\",\"role\":\"GUARD\"}");

		rabbit.convertAndSend(exchange, "security.patrullaje", payload);
		rabbit.convertAndSend(exchange, "security.patrullaje", payload);

		assertThat(await(() -> ownDeliveries(guard.getId()) == 1)).isTrue();
		assertThat(ownDeliveries(guard.getId())).isEqualTo(1);
	}

	@Test
	void readStateOfSharedNotificationIsPerUser() {
		UUID conjunto = UUID.randomUUID();
		UUID userA = UUID.randomUUID();
		UUID userB = UUID.randomUUID();
		InboxNotification shared = inbox.save(InboxNotification.forConjunto(UUID.randomUUID(), conjunto,
				"Aviso", "General", "announcements", "HIGH", null, null, Instant.now()));
		InboxNotification copy = inbox.save(shared.readCopyFor(userA, Instant.now()));

		assertThat(inbox.countUnread(conjunto, userA, "ADMIN")).isZero();
		assertThat(inbox.countUnread(conjunto, userB, "ADMIN")).isEqualTo(1);
		assertThat(inbox.findUnreadForUser(conjunto, userA, "ADMIN", PageRequest.of(0, 20)).getTotalElements())
				.isZero();
		assertThat(inbox.findUnreadForUser(conjunto, userB, "ADMIN", PageRequest.of(0, 20)).getTotalElements())
				.isEqualTo(1);
		assertThat(inbox.findForUser(conjunto, userA, "ADMIN", PageRequest.of(0, 20)).getContent())
				.extracting(InboxNotification::getId).containsExactly(copy.getId());
		assertThat(inbox.findForUser(conjunto, userB, "ADMIN", PageRequest.of(0, 20)).getContent())
				.extracting(InboxNotification::getId).containsExactly(shared.getId());
		assertThat(inbox.findSharedWithoutCopyForUser(conjunto, userA, "ADMIN")).isEmpty();
		assertThat(inbox.findSharedWithoutCopyForUser(conjunto, userB, "ADMIN"))
				.extracting(InboxNotification::getId).containsExactly(shared.getId());
	}

	private long ownDeliveries(UUID tokenId) {
		return deliveries.findAll().stream().filter(d -> d.getTokenId().equals(tokenId)).count();
	}

	private String event(UUID conjunto, UUID eventId, String audience) {
		return """
				{"eventId":"%s","eventType":"security.visitor.arrived","occurredAt":"2026-10-11T15:04:05Z",
				"conjuntoId":"%s","audience":%s,
				"notification":{"title":"Visita","body":"En portería","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto, audience);
	}

	private boolean awaitDeliveries(long expected) {
		return await(() -> deliveries.count() >= expected);
	}

	private boolean awaitDlq(long expected) {
		return await(() -> rabbit.execute(channel -> channel.queueDeclarePassive(dlq).getMessageCount()) >= expected);
	}

	private boolean await(java.util.function.BooleanSupplier condition) {
		long deadline = System.currentTimeMillis() + 30_000;
		while (System.currentTimeMillis() < deadline) {
			try {
				if (condition.getAsBoolean()) {
					return true;
				}
				Thread.sleep(250);
			} catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return false;
			} catch (RuntimeException ex) {
				try {
					Thread.sleep(250);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					return false;
				}
			}
		}
		return false;
	}
}

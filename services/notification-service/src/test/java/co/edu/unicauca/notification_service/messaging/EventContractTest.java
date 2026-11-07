package co.edu.unicauca.notification_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class EventContractTest {

	private final ObjectMapper mapper = new ObjectMapper();

	@Test
	void parsesUserAudienceEvent() {
		UUID eventId = UUID.randomUUID();
		UUID conjunto = UUID.randomUUID();
		UUID user = UUID.randomUUID();
		String payload = """
				{"eventId":"%s","eventType":"requests.created","occurredAt":"2026-10-11T15:04:05Z",
				"conjuntoId":"%s","audience":{"type":"USER","userIds":["%s"]},
				"notification":{"title":"Hola","body":"Mundo","channel":"requests","priority":"HIGH"},
				"data":{"deepLink":"urbanguard://x"}}"""
				.formatted(eventId, conjunto, user);

		EventContract.DomainEvent event = EventContract.parse(payload, mapper);

		assertThat(event.eventId()).isEqualTo(eventId);
		assertThat(event.audience().type()).isEqualTo(EventContract.AudienceType.USER);
		assertThat(event.audience().userIds()).containsExactly(user);
		assertThat(event.notification().channel()).isEqualTo("requests");
		assertThat(event.data()).containsEntry("deepLink", "urbanguard://x");
	}

	@Test
	void parsesRoleAndConjuntoAudienceWithoutData() {
		String payload = """
				{"eventId":"%s","eventType":"security.visitor.arrived","occurredAt":"2026-10-11T15:04:05Z",
				"conjuntoId":"%s","audience":{"type":"ROLE","role":"GUARD"},
				"notification":{"title":"Visita","body":"Portería","channel":"visitors","priority":"NORMAL"}}"""
				.formatted(UUID.randomUUID(), UUID.randomUUID());

		EventContract.DomainEvent event = EventContract.parse(payload, mapper);

		assertThat(event.audience().type()).isEqualTo(EventContract.AudienceType.ROLE);
		assertThat(event.audience().role()).isEqualTo("GUARD");
		assertThat(event.data()).isEmpty();
	}

	@Test
	void rejectsBrokenJsonAndMissingFields() {
		assertThatThrownBy(() -> EventContract.parse("{ roto", mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("  ", mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("[]", mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("{}", mapper))
				.isInstanceOf(InvalidEventException.class);
	}

	@Test
	void rejectsMalformedShapes() {
		UUID eventId = UUID.randomUUID();
		UUID conjunto = UUID.randomUUID();
		assertThatThrownBy(() -> EventContract.parse(null, mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":"CONJUNTO",
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},"notification":"aviso"}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"},
				"data":[]}""".formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":7,"occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"USER","userIds":"%s"},
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto, UUID.randomUUID()), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"USER","userIds":[7]},
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"ROLE","role":7},
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse("""
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},
				"notification":{"title":"","body":"b","channel":"visitors","priority":"HIGH"}}"""
				.formatted(eventId, conjunto), mapper)).isInstanceOf(InvalidEventException.class);
	}

	@Test
	void rejectsBadUuidsAndDates() {
		String base = """
				{"eventId":"%s","eventType":"x","occurredAt":"%s","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},
				"notification":{"title":"t","body":"b","channel":"patrol","priority":"HIGH"}}""";
		assertThatThrownBy(() -> EventContract.parse(base.formatted("no-uuid",
				"2026-10-11T15:04:05Z", UUID.randomUUID()), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(UUID.randomUUID(),
				"ayer", UUID.randomUUID()), mapper))
				.isInstanceOf(InvalidEventException.class);
	}

	@Test
	void rejectsInvalidAudience() {
		String base = """
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":%s,
				"notification":{"title":"t","body":"b","channel":"visitors","priority":"HIGH"}}""";
		UUID eventId = UUID.randomUUID();
		UUID conjunto = UUID.randomUUID();
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"type\":\"USER\",\"userIds\":[]}"), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"type\":\"USER\",\"userIds\":[\"no-uuid\"]}"), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"type\":\"ROLE\",\"role\":\"VECINO\"}"), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"type\":\"TOPIC\"}"), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"type\":\"ROLE\"}"), mapper))
				.isInstanceOf(InvalidEventException.class);
	}

	@Test
	void acceptsThePqrsChannel() {
		String payload = """
				{"eventId":"%s","eventType":"community.pqrs.status_changed","occurredAt":"2026-10-11T15:04:05Z",
				"conjuntoId":"%s","audience":{"type":"USER","userIds":["%s"]},
				"notification":{"title":"Tu PQRS fue resuelta","body":"Se reparó la fuga","channel":"pqrs",
				"priority":"HIGH"},"data":{"deepLink":"urbanguard://pqrs/%s","status":"RESOLVED"}}"""
				.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

		EventContract.DomainEvent event = EventContract.parse(payload, mapper);

		assertThat(event.eventType()).isEqualTo("community.pqrs.status_changed");
		assertThat(event.notification().channel()).isEqualTo("pqrs");
		assertThat(event.notification().priority()).isEqualTo("HIGH");
		assertThat(event.data()).containsEntry("status", "RESOLVED");
	}

	@Test
	void acceptsThePackagesChannel() {
		UUID packageId = UUID.randomUUID();
		String payload = """
				{"eventId":"%s","eventType":"security.packages.registered","occurredAt":"2026-11-07T12:00:00Z",
				"conjuntoId":"%s","audience":{"type":"USER","userIds":["%s"]},
				"notification":{"title":"Paquete recibido","body":"Paquete para Ana Gomez","channel":"packages",
				"priority":"NORMAL"},"data":{"packageId":"%s","deepLink":"urbanguard://packages?packageId=%s"}}"""
				.formatted(packageId, UUID.randomUUID(), UUID.randomUUID(), packageId, packageId);

		EventContract.DomainEvent event = EventContract.parse(payload, mapper);

		assertThat(event.eventType()).isEqualTo("security.packages.registered");
		assertThat(event.notification().channel()).isEqualTo("packages");
		assertThat(event.notification().priority()).isEqualTo("NORMAL");
		assertThat(event.data()).containsEntry("packageId", packageId.toString());
		assertThat(event.data().get("deepLink")).isEqualTo("urbanguard://packages?packageId=" + packageId);
	}

	@Test
	void rejectsInvalidNotificationAndNonStringData() {
		String base = """
				{"eventId":"%s","eventType":"x","occurredAt":"2026-10-11T15:04:05Z","conjuntoId":"%s",
				"audience":{"type":"CONJUNTO"},"notification":%s%s}""";
		UUID eventId = UUID.randomUUID();
		UUID conjunto = UUID.randomUUID();
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"title\":\"t\",\"body\":\"b\",\"channel\":\"sms\",\"priority\":\"HIGH\"}", ""), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"title\":\"t\",\"body\":\"b\",\"channel\":\"visitors\",\"priority\":\"URGENT\"}", ""), mapper))
				.isInstanceOf(InvalidEventException.class);
		assertThatThrownBy(() -> EventContract.parse(base.formatted(eventId, conjunto,
				"{\"title\":\"t\",\"body\":\"b\",\"channel\":\"visitors\",\"priority\":\"HIGH\"}",
					",\"data\":{\"count\":3}"), mapper))
				.isInstanceOf(InvalidEventException.class);
	}

	@Test
	void parsesAnnouncementsPublishedPayloadFromCommunityService() {
		String payload = """
				{"eventId":"%s","eventType":"announcements.published","occurredAt":"2026-10-27T10:00:00Z",
				"conjuntoId":"%s","audience":{"type":"USER","userIds":["%s","%s"]},
				"notification":{"title":"Nuevo comunicado","body":"Título de prueba","channel":"announcements","priority":"NORMAL"},
				"data":{"deepLink":"urbanguard://news","announcementId":"%s"}}"""
				.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
		EventContract.DomainEvent event = EventContract.parse(payload, mapper);
		assertThat(event.eventType()).isEqualTo("announcements.published");
		assertThat(event.audience().type()).isEqualTo(EventContract.AudienceType.USER);
		assertThat(event.audience().userIds()).hasSize(2);
		assertThat(event.notification().channel()).isEqualTo("announcements");
		assertThat(event.notification().priority()).isEqualTo("NORMAL");
		assertThat(event.notification().title()).isEqualTo("Nuevo comunicado");
		assertThat(event.notification().body()).isEqualTo("Título de prueba");
		assertThat(event.data().get("deepLink")).isEqualTo("urbanguard://news");
		assertThat(event.data().get("announcementId")).isNotBlank();
	}
}

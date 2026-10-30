package co.edu.unicauca.notification_service.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.InboxNotification;
import co.edu.unicauca.notification_service.messaging.EventContract;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.repository.InboxNotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class InboxServiceTest {

	@Mock
	InboxNotificationRepository inbox;

	@Mock
	DeviceTokenRepository tokens;

	@Mock
	ObjectMapper mapper;

	@InjectMocks
	InboxService service;

	@Test
	void persistForUserSavesAll() throws Exception {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		UUID user1 = UUID.randomUUID();
		UUID user2 = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.USER, List.of(user1, user2),
				null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		Map<String, String> data = Map.of("deepLink", "/rondas/1", "k", "v");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				Instant.parse("2026-10-29T01:00:00Z"), conjuntoId, audience, notification, data);
		when(mapper.writeValueAsString(data)).thenReturn("{\"k\":\"v\"}");

		service.persist(event);

		verify(inbox, times(2)).save(any(InboxNotification.class));
	}

	@Test
	void persistForUserWithEmptyListSavesNothing() {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.USER, List.of(), null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				Instant.now(), conjuntoId, audience, notification, null);

		service.persist(event);

		verify(inbox, times(0)).save(any());
	}

	@Test
	void persistForRoleNullRoleReturns() {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.ROLE, List.of(), null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				Instant.now(), conjuntoId, audience, notification, null);

		service.persist(event);

		verify(inbox, times(0)).save(any());
	}

	@Test
	void persistForRoleSaves() {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.ROLE, List.of(), "ADMIN");
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				Instant.now(), conjuntoId, audience, notification, Map.of());

		service.persist(event);

		verify(inbox).save(any(InboxNotification.class));
	}

	@Test
	void persistForConjuntoSaves() {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.CONJUNTO, List.of(),
				null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				null, conjuntoId, audience, notification, null);

		service.persist(event);

		verify(inbox).save(any(InboxNotification.class));
	}

	@Test
	void duplicateIsIgnored() {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		UUID user1 = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.USER, List.of(user1),
				null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				null, conjuntoId, audience, notification, null);
		doThrow(new DataIntegrityViolationException("dup")).when(inbox).save(any(InboxNotification.class));

		service.persist(event);

		verify(inbox).save(any(InboxNotification.class));
	}

	@Test
	void serializeDataHandlesException() throws Exception {
		UUID eventId = UUID.randomUUID();
		UUID conjuntoId = UUID.randomUUID();
		UUID user1 = UUID.randomUUID();
		EventContract.Audience audience = new EventContract.Audience(EventContract.AudienceType.USER, List.of(user1),
				null);
		EventContract.Notification notification = new EventContract.Notification("Titulo", "Cuerpo", "PUSH", "HIGH");
		Map<String, String> data = Map.of("k", "v");
		EventContract.DomainEvent event = new EventContract.DomainEvent(eventId, "security.patrol.non_compliant",
				Instant.now(), conjuntoId, audience, notification, data);
		when(mapper.writeValueAsString(data)).thenThrow(new RuntimeException("bad"));

		service.persist(event);

		verify(inbox).save(any(InboxNotification.class));
	}
}

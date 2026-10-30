package co.edu.unicauca.notification_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import co.edu.unicauca.notification_service.entity.ProcessedEvent;
import co.edu.unicauca.notification_service.messaging.EventContract;
import co.edu.unicauca.notification_service.push.PushSender;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.repository.NotificationDeliveryRepository;
import co.edu.unicauca.notification_service.repository.ProcessedEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class NotificationDispatcherTest {

	@Mock
	DeviceTokenRepository tokens;
	@Mock
	ProcessedEventRepository processed;
	@Mock
	NotificationDeliveryRepository deliveries;
	@Mock
	PushSender sender;
	@InjectMocks
	NotificationDispatcher dispatcher;

	private final UUID conjuntoId = UUID.randomUUID();

	@Test
	void duplicateEventIsAcknowledgedWithoutSending() {
		EventContract.DomainEvent event = roleEvent("GUARD");

		when(processed.existsById(event.eventId())).thenReturn(true);

		dispatcher.dispatch(event);

		verify(sender, never()).sendBatch(any(), any());
		verify(processed, never()).save(any());
	}

	@Test
	void eventWithoutAudienceIsRecorded() {
		EventContract.DomainEvent event = roleEvent("GUARD");

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleAndActiveTrue(conjuntoId, "GUARD")).thenReturn(List.of());
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());

		dispatcher.dispatch(event);

		verify(sender, never()).sendBatch(any(), any());
		verify(processed).save(any(ProcessedEvent.class));
	}

	@Test
	void resolvesUserAudienceOnlyWithinConjunto() {
		UUID user = UUID.randomUUID();
		EventContract.DomainEvent event = userEvent(List.of(user));
		DeviceToken token = DeviceToken.register(user, conjuntoId, "RESIDENT", "fcm-1", null);

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndUserIdInAndActiveTrue(conjuntoId, List.of(user))).thenReturn(List.of(token));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());
		when(sender.sendBatch(any(), any())).thenReturn(
				List.of(new PushSender.PushOutcome(token.getId(), NotificationDelivery.SENT, "m-1", null)));

		dispatcher.dispatch(event);

		verify(tokens).findByConjuntoIdAndUserIdInAndActiveTrue(conjuntoId, List.of(user));
		ArgumentCaptor<NotificationDelivery> saved = ArgumentCaptor.forClass(NotificationDelivery.class);
		verify(deliveries).save(saved.capture());
		assertThat(saved.getValue().getStatus()).isEqualTo(NotificationDelivery.SENT);
		assertThat(saved.getValue().getFcmMessageId()).isEqualTo("m-1");
		verify(processed).save(any(ProcessedEvent.class));
	}

	@Test
	void invalidTokenIsDeactivatedAndFailedIsRecorded() {
		EventContract.DomainEvent event = conjuntoEvent();
		DeviceToken bad = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-bad", null);
		DeviceToken failed = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-fail", null);

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleInAndActiveTrue(conjuntoId, DeviceToken.BUSINESS_ROLES)).thenReturn(List.of(bad, failed));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());
		when(sender.sendBatch(any(), any())).thenReturn(List.of(
				new PushSender.PushOutcome(bad.getId(), NotificationDelivery.TOKEN_INVALID, null, "UNREGISTERED"),
				new PushSender.PushOutcome(failed.getId(), NotificationDelivery.FAILED, null, "UNAVAILABLE")));

		dispatcher.dispatch(event);

		assertThat(bad.isActive()).isFalse();
		assertThat(failed.isActive()).isTrue();
	}

	@Test
	void alreadySentTokensAreNotRetried() {
		EventContract.DomainEvent event = conjuntoEvent();
		DeviceToken token = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-1", null);

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleInAndActiveTrue(conjuntoId, DeviceToken.BUSINESS_ROLES)).thenReturn(List.of(token));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of(token.getId()));

		dispatcher.dispatch(event);

		verify(sender, never()).sendBatch(any(), any());
		verify(processed).save(any(ProcessedEvent.class));
	}

	@Test
	void outcomeForUnknownTokenIsRecordedWithoutDeactivation() {
		EventContract.DomainEvent event = conjuntoEvent();
		DeviceToken token = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-1", null);
		UUID ghost = UUID.randomUUID();

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleInAndActiveTrue(conjuntoId, DeviceToken.BUSINESS_ROLES)).thenReturn(List.of(token));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());
		when(sender.sendBatch(any(), any())).thenReturn(List.of(
				new PushSender.PushOutcome(ghost, NotificationDelivery.TOKEN_INVALID, null, "UNREGISTERED")));

		dispatcher.dispatch(event);

		assertThat(token.isActive()).isTrue();
		ArgumentCaptor<NotificationDelivery> saved = ArgumentCaptor.forClass(NotificationDelivery.class);
		verify(deliveries).save(saved.capture());
		assertThat(saved.getValue().getTokenId()).isEqualTo(ghost);
	}

	@Test
	void transientBatchFailurePropagatesForRetry() {
		EventContract.DomainEvent event = conjuntoEvent();
		DeviceToken token = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-1", null);

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleInAndActiveTrue(conjuntoId, DeviceToken.BUSINESS_ROLES)).thenReturn(List.of(token));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());
		when(sender.sendBatch(any(), any()))
				.thenThrow(new PushSender.TransientPushException("cuota", new RuntimeException("429")));

		assertThatThrownBy(() -> dispatcher.dispatch(event))
				.isInstanceOf(PushSender.TransientPushException.class);
		verify(processed, never()).save(any());
	}

	@Test
	void concurrentDuplicateIsTreatedAsDuplicate() {
		EventContract.DomainEvent event = conjuntoEvent();
		DeviceToken token = DeviceToken.register(UUID.randomUUID(), conjuntoId, "GUARD", "fcm-1", null);

		when(processed.existsById(event.eventId())).thenReturn(false);
		when(tokens.findByConjuntoIdAndRoleInAndActiveTrue(conjuntoId, DeviceToken.BUSINESS_ROLES)).thenReturn(List.of(token));
		when(deliveries.findSentTokenIdsByEventId(event.eventId())).thenReturn(List.of());
		when(sender.sendBatch(any(), any())).thenReturn(
				List.of(new PushSender.PushOutcome(token.getId(), NotificationDelivery.SENT, "m-1", null)));
		when(processed.save(any())).thenThrow(new DataIntegrityViolationException("dup"));

		assertThatCode(() -> dispatcher.dispatch(event)).doesNotThrowAnyException();
		verify(deliveries).save(any(NotificationDelivery.class));
		verify(processed).save(any(ProcessedEvent.class));
	}

	@Test
	void dispatchesToMultipleUserIdsAndIsIdempotent() {
		UUID conjunto = UUID.randomUUID();
		UUID user1 = UUID.randomUUID();
		UUID user2 = UUID.randomUUID();
		DeviceToken t1 = DeviceToken.register(user1, conjunto, "RESIDENT", "f1", null);
		DeviceToken t2 = DeviceToken.register(user2, conjunto, "RESIDENT", "f2", null);
		when(tokens.findByConjuntoIdAndUserIdInAndActiveTrue(eq(conjunto), any(List.class))).thenReturn(List.of(t1, t2));
		when(deliveries.findSentTokenIdsByEventId(any(UUID.class))).thenReturn(List.of());
		when(sender.sendBatch(any(List.class), any(PushSender.PushContent.class)))
				.thenAnswer(call -> {
					List<PushSender.PushTarget> targets = call.getArgument(0);
					return targets.stream()
							.map(target -> new PushSender.PushOutcome(target.tokenId(), NotificationDelivery.SENT, "m-" + target.tokenId(), null))
							.toList();
				});
		UUID eventId = UUID.randomUUID();
		when(processed.existsById(eventId)).thenReturn(false, true);
		EventContract.DomainEvent event = new EventContract.DomainEvent(
				eventId,
				"announcements.published",
				Instant.now(),
				conjunto,
				new EventContract.Audience(EventContract.AudienceType.USER, List.of(user1, user2), null),
				new EventContract.Notification("Nuevo comunicado", "Título de prueba", "announcements", "NORMAL"),
				Map.of("deepLink", "urbanguard://news", "announcementId", UUID.randomUUID().toString()));
		dispatcher.dispatch(event);
		dispatcher.dispatch(event);
		ArgumentCaptor<List<PushSender.PushTarget>> captor = ArgumentCaptor.forClass(List.class);
		verify(sender, Mockito.times(1)).sendBatch(captor.capture(), any(PushSender.PushContent.class));
		assertThat(captor.getValue()).hasSize(2);
		verify(processed, Mockito.times(1)).save(any(ProcessedEvent.class));
	}

	private EventContract.DomainEvent roleEvent(String role) {
		return new EventContract.DomainEvent(UUID.randomUUID(), "security.patrullaje", Instant.now(), conjuntoId,
				new EventContract.Audience(EventContract.AudienceType.ROLE, List.of(), role),
				new EventContract.Notification("t", "b", "patrol", "NORMAL"), Map.of());
	}

	private EventContract.DomainEvent userEvent(List<UUID> users) {
		return new EventContract.DomainEvent(UUID.randomUUID(), "requests.created", Instant.now(), conjuntoId,
				new EventContract.Audience(EventContract.AudienceType.USER, users, null),
				new EventContract.Notification("t", "b", "requests", "HIGH"), Map.of());
	}

	private EventContract.DomainEvent conjuntoEvent() {
		return new EventContract.DomainEvent(UUID.randomUUID(), "community.aviso", Instant.now(), conjuntoId,
				new EventContract.Audience(EventContract.AudienceType.CONJUNTO, List.of(), null),
				new EventContract.Notification("t", "b", "announcements", "NORMAL"), Map.of());
	}
}

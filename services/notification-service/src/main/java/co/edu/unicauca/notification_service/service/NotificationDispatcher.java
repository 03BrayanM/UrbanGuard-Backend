package co.edu.unicauca.notification_service.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import co.edu.unicauca.notification_service.entity.ProcessedEvent;
import co.edu.unicauca.notification_service.messaging.EventContract;
import co.edu.unicauca.notification_service.push.PushSender;
import co.edu.unicauca.notification_service.push.PushSupport;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.repository.NotificationDeliveryRepository;
import co.edu.unicauca.notification_service.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Procesa un evento validado: idempotencia, resolución de audiencia siempre
 * filtrada por {@code conjuntoId}, envío por lotes y registro de entregas.
 * {@code processed_events} y {@code notification_deliveries} se persisten en
 * la misma transacción después del intento de envío; un choque de PK
 * concurrente en {@code processed_events} se trata como duplicado.
 */
@Service
public class NotificationDispatcher {

	private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

	private final DeviceTokenRepository tokens;
	private final ProcessedEventRepository processed;
	private final NotificationDeliveryRepository deliveries;
	private final PushSender sender;

	public NotificationDispatcher(DeviceTokenRepository tokens, ProcessedEventRepository processed,
			NotificationDeliveryRepository deliveries, PushSender sender) {
		this.tokens = tokens;
		this.processed = processed;
		this.deliveries = deliveries;
		this.sender = sender;
	}

	@Transactional
	public void dispatch(EventContract.DomainEvent event) {
		if (processed.existsById(event.eventId())) {
			log.info("evento duplicado eventId={}", event.eventId());
			return;
		}
		List<DeviceToken> audience = resolve(event);
		Set<UUID> sent = Set.copyOf(deliveries.findSentTokenIdsByEventId(event.eventId()));
		List<DeviceToken> pending = audience.stream()
				.filter(token -> !sent.contains(token.getId()))
				.toList();
		if (pending.isEmpty()) {
			processed.save(ProcessedEvent.of(event.eventId()));
			log.info("evento sin audiencia eventId={} tipo={}", event.eventId(), event.eventType());
			return;
		}
		PushSender.PushContent content = new PushSender.PushContent(
				event.notification().title(), event.notification().body(), event.data(),
				event.notification().channel(), event.notification().priority());
		Map<UUID, DeviceToken> byId = pending.stream()
				.collect(Collectors.toMap(DeviceToken::getId, token -> token));
		List<PushSender.PushTarget> targets = pending.stream()
				.map(token -> new PushSender.PushTarget(token.getId(), token.getFcmToken()))
				.toList();
		List<PushSender.PushOutcome> outcomes = sender.sendBatch(targets, content);
		try {
			outcomes.forEach(outcome -> register(event, byId.get(outcome.tokenId()), outcome));
			processed.save(ProcessedEvent.of(event.eventId()));
		} catch (DataIntegrityViolationException ex) {
			// Duplicado concurrente: otro worker registró el evento primero.
			log.info("evento duplicado concurrente eventId={}", event.eventId());
		}
		log.info("evento procesado eventId={} tipo={} tokens={}", event.eventId(), event.eventType(), pending.size());
	}

	/**
	 * Resuelve destinatarios siempre acotados al {@code conjuntoId} del evento.
	 * El envío a todo el conjunto exige un rol de negocio: un token provisional
	 * (solicitud de vinculación aún sin resolver) solo recibe eventos dirigidos
	 * a él por {@code USER}.
	 */
	private List<DeviceToken> resolve(EventContract.DomainEvent event) {
		return switch (event.audience().type()) {
			case USER -> tokens.findByConjuntoIdAndUserIdInAndActiveTrue(event.conjuntoId(), event.audience().userIds());
			case ROLE -> tokens.findByConjuntoIdAndRoleAndActiveTrue(event.conjuntoId(), event.audience().role());
			case CONJUNTO -> tokens.findByConjuntoIdAndRoleInAndActiveTrue(event.conjuntoId(),
					DeviceToken.BUSINESS_ROLES);
		};
	}

	private void register(EventContract.DomainEvent event, DeviceToken token, PushSender.PushOutcome outcome) {
		if (NotificationDelivery.TOKEN_INVALID.equals(outcome.status()) && token != null) {
			token.deactivate();
			log.info("token desactivado eventId={} token={}", event.eventId(), PushSupport.truncate(token.getFcmToken()));
		}
		deliveries.save(NotificationDelivery.of(event.eventId(), outcome.tokenId(), outcome.status(),
				outcome.fcmMessageId(), outcome.errorCode()));
	}
}

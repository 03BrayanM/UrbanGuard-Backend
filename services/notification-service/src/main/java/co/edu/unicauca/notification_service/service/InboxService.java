package co.edu.unicauca.notification_service.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.entity.InboxNotification;
import co.edu.unicauca.notification_service.messaging.EventContract;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import co.edu.unicauca.notification_service.repository.InboxNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class InboxService {

	private static final Logger log = LoggerFactory.getLogger(InboxService.class);

	private final InboxNotificationRepository inbox;
	private final DeviceTokenRepository tokens;
	private final ObjectMapper mapper;

	public InboxService(InboxNotificationRepository inbox, DeviceTokenRepository tokens, ObjectMapper mapper) {
		this.inbox = inbox;
		this.tokens = tokens;
		this.mapper = mapper;
	}

	@Transactional
	public void persist(EventContract.DomainEvent event) {
		Map<String, String> data = event.data();
		String deepLink = data == null ? null : data.get("deepLink");
		String dataJson = serializeData(data);
		Instant createdAt = event.occurredAt() != null ? event.occurredAt() : Instant.now();

		switch (event.audience().type()) {
			case USER -> {
				List<UUID> userIds = event.audience().userIds();
				List<InboxNotification> list = new ArrayList<>();
				for (UUID userId : userIds) {
					list.add(InboxNotification.forUser(event.eventId(), event.conjuntoId(), userId,
							event.notification().title(), event.notification().body(), event.notification().channel(),
							event.notification().priority(), dataJson, deepLink, createdAt));
				}
				saveAll(list);
			}
			case ROLE -> {
				String role = event.audience().role();
				if (role == null) {
					return;
				}
				InboxNotification notification = InboxNotification.forRole(event.eventId(), event.conjuntoId(), role,
						event.notification().title(), event.notification().body(), event.notification().channel(),
						event.notification().priority(), dataJson, deepLink, createdAt);
				saveOne(notification);
			}
			case CONJUNTO -> {
				InboxNotification notification = InboxNotification.forConjunto(event.eventId(), event.conjuntoId(),
						event.notification().title(), event.notification().body(), event.notification().channel(),
						event.notification().priority(), dataJson, deepLink, createdAt);
				saveOne(notification);
			}
		}
	}

	private void saveAll(List<InboxNotification> list) {
		for (InboxNotification notification : list) {
			saveOne(notification);
		}
	}

	private void saveOne(InboxNotification notification) {
		try {
			inbox.save(notification);
		} catch (DataIntegrityViolationException ex) {
			log.debug("inbox duplicado eventId={} userId={} role={}", notification.getEventId(),
					notification.getUserId(), notification.getRole());
		}
	}

	private String serializeData(Map<String, String> data) {
		if (data == null || data.isEmpty()) {
			return null;
		}
		try {
			return mapper.writeValueAsString(data);
		} catch (Exception ex) {
			log.debug("no se pudo serializar data de inbox", ex);
			return null;
		}
	}
}

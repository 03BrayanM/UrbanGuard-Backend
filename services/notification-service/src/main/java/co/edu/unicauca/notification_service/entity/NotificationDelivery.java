package co.edu.unicauca.notification_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Resultado del intento de entrega de un evento a un token concreto.
 */
@Entity
@Table(name = "notification_deliveries")
public class NotificationDelivery {

	public static final String SENT = "SENT";
	public static final String FAILED = "FAILED";
	public static final String TOKEN_INVALID = "TOKEN_INVALID";

	@Id
	private UUID id;

	@Column(name = "event_id", nullable = false)
	private UUID eventId;

	@Column(name = "token_id", nullable = false)
	private UUID tokenId;

	@Column(name = "status", nullable = false, length = 16)
	private String status;

	@Column(name = "fcm_message_id", length = 256)
	private String fcmMessageId;

	@Column(name = "error_code", length = 64)
	private String errorCode;

	@Column(name = "sent_at", nullable = false, updatable = false)
	private Instant sentAt;

	protected NotificationDelivery() {
	}

	private NotificationDelivery(UUID eventId, UUID tokenId, String status, String fcmMessageId, String errorCode) {
		this.id = UUID.randomUUID();
		this.eventId = eventId;
		this.tokenId = tokenId;
		this.status = status;
		this.fcmMessageId = fcmMessageId;
		this.errorCode = errorCode;
		this.sentAt = Instant.now();
	}

	public static NotificationDelivery of(UUID eventId, UUID tokenId, String status, String fcmMessageId, String errorCode) {
		return new NotificationDelivery(eventId, tokenId, status, fcmMessageId, errorCode);
	}

	public UUID getId() {
		return id;
	}

	public UUID getEventId() {
		return eventId;
	}

	public UUID getTokenId() {
		return tokenId;
	}

	public String getStatus() {
		return status;
	}

	public String getFcmMessageId() {
		return fcmMessageId;
	}

	public String getErrorCode() {
		return errorCode;
	}

	public Instant getSentAt() {
		return sentAt;
	}
}

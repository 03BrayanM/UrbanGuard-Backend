package co.edu.unicauca.notification_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Registro de eventos ya procesados (idempotencia del consumer).
 * La PK es el candado final ante entregas duplicadas concurrentes.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent {

	@Id
	@Column(name = "event_id")
	private UUID eventId;

	@Column(name = "processed_at", nullable = false, updatable = false)
	private Instant processedAt;

	protected ProcessedEvent() {
	}

	private ProcessedEvent(UUID eventId) {
		this.eventId = eventId;
		this.processedAt = Instant.now();
	}

	public static ProcessedEvent of(UUID eventId) {
		return new ProcessedEvent(eventId);
	}

	public UUID getEventId() {
		return eventId;
	}

	public Instant getProcessedAt() {
		return processedAt;
	}
}

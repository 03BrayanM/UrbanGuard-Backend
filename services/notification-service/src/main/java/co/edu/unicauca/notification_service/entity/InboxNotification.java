package co.edu.unicauca.notification_service.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "inbox_notifications")
public class InboxNotification {

	@Id
	private UUID id;

	@Column(name = "event_id", nullable = false)
	private UUID eventId;

	@Column(name = "complex_id", nullable = false)
	private UUID complexId;

	@Column(name = "user_id")
	private UUID userId;

	@Column(name = "role")
	private String role;

	@Column(nullable = false)
	private String title;

	@Column(nullable = false, columnDefinition = "text")
	private String body;

	@Column(nullable = false)
	private String channel;

	@Column(nullable = false)
	private String priority;

	@Column(name = "data_json", columnDefinition = "text")
	private String dataJson;

	@Column(name = "deep_link")
	private String deepLink;

	@Column(name = "read_at")
	private Instant readAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected InboxNotification() {
	}

	private InboxNotification(UUID id, UUID eventId, UUID complexId, UUID userId, String role,
			String title, String body, String channel, String priority, String dataJson, String deepLink,
			Instant createdAt) {
		this.id = id;
		this.eventId = eventId;
		this.complexId = complexId;
		this.userId = userId;
		this.role = role;
		this.title = title;
		this.body = body;
		this.channel = channel;
		this.priority = priority;
		this.dataJson = dataJson;
		this.deepLink = deepLink;
		this.createdAt = createdAt;
	}

	public static InboxNotification forUser(UUID eventId, UUID complexId, UUID userId,
			String title, String body, String channel, String priority, String dataJson, String deepLink,
			Instant createdAt) {
		return new InboxNotification(UUID.randomUUID(), eventId, complexId, userId, null, title, body,
				channel, priority, dataJson, deepLink, createdAt);
	}

	public static InboxNotification forRole(UUID eventId, UUID complexId, String role,
			String title, String body, String channel, String priority, String dataJson, String deepLink,
			Instant createdAt) {
		return new InboxNotification(UUID.randomUUID(), eventId, complexId, null, role, title, body,
				channel, priority, dataJson, deepLink, createdAt);
	}

	public static InboxNotification forConjunto(UUID eventId, UUID complexId,
			String title, String body, String channel, String priority, String dataJson, String deepLink,
			Instant createdAt) {
		return new InboxNotification(UUID.randomUUID(), eventId, complexId, null, null, title, body,
				channel, priority, dataJson, deepLink, createdAt);
	}

	public InboxNotification readCopyFor(UUID userId, Instant readAt) {
		InboxNotification copy = new InboxNotification(UUID.randomUUID(), eventId, complexId, userId, null,
				title, body, channel, priority, dataJson, deepLink, createdAt);
		copy.readAt = readAt;
		return copy;
	}

	public UUID getId() {
		return id;
	}

	public UUID getEventId() {
		return eventId;
	}

	public UUID getComplexId() {
		return complexId;
	}

	public UUID getUserId() {
		return userId;
	}

	public String getRole() {
		return role;
	}

	public String getTitle() {
		return title;
	}

	public String getBody() {
		return body;
	}

	public String getChannel() {
		return channel;
	}

	public String getPriority() {
		return priority;
	}

	public String getDataJson() {
		return dataJson;
	}

	public String getDeepLink() {
		return deepLink;
	}

	public Instant getReadAt() {
		return readAt;
	}

	public void markRead() {
		if (this.readAt == null) {
			this.readAt = Instant.now();
		}
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}

package co.edu.unicauca.notification_service.entity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Token FCM de un dispositivo. La unicidad es por par
 * {@code (fcm_token, conjunto_id)}: un mismo dispositivo puede registrarse en
 * varios conjuntos, y un teléfono compartido se resuelve reasignando el
 * {@code user_id} dentro del par.
 *
 * <p>El {@code user_id} es el {@code public_id} UUID de identity-service, nunca
 * el {@code sub} de Auth0.
 */
@Entity
@Table(name = "device_tokens", uniqueConstraints = @UniqueConstraint(
		name = "uq_device_tokens_fcm_conjunto", columnNames = {"fcm_token", "conjunto_id"}))
public class DeviceToken {

	/**
	 * Rol provisional de quien solicitó vincularse a un conjunto y aún no ha
	 * sido aprobado. Nunca coincide con una audiencia {@code ROLE} (el contrato
	 * de eventos solo admite RESIDENT|GUARD|ADMIN) y queda excluido del fan-out
	 * {@code CONJUNTO}: el solicitante solo recibe eventos dirigidos a él.
	 */
	public static final String PROVISIONAL_ROLE = "PENDING";

	/** Roles de negocio: los únicos que participan en audiencias ROLE/CONJUNTO. */
	public static final List<String> BUSINESS_ROLES = List.of("RESIDENT", "GUARD", "ADMIN");

	public static boolean isBusinessRole(String role) {
		return role != null && BUSINESS_ROLES.contains(role);
	}

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Column(name = "conjunto_id", nullable = false)
	private UUID conjuntoId;

	@Column(name = "role", nullable = false, length = 32)
	private String role;

	@Column(name = "fcm_token", nullable = false, length = 512)
	private String fcmToken;

	@Column(name = "device_id", length = 128)
	private String deviceId;

	@Column(name = "platform", nullable = false, length = 16)
	private String platform;

	@Column(name = "active", nullable = false)
	private boolean active;

	@Column(name = "last_seen_at", nullable = false)
	private Instant lastSeenAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected DeviceToken() {
	}

	private DeviceToken(UUID userId, UUID conjuntoId, String role, String fcmToken, String deviceId) {
		this.id = UUID.randomUUID();
		this.userId = userId;
		this.conjuntoId = conjuntoId;
		this.role = role;
		this.fcmToken = fcmToken;
		this.deviceId = deviceId;
		this.platform = "ANDROID";
		this.active = true;
		this.lastSeenAt = Instant.now();
		this.createdAt = Instant.now();
	}

	public static DeviceToken register(UUID userId, UUID conjuntoId, String role, String fcmToken, String deviceId) {
		return new DeviceToken(userId, conjuntoId, role, fcmToken, deviceId);
	}

	/** Reasignación (teléfono compartido): el token cambia de dueño y se reactiva. */
	public void reassign(UUID userId, String role, String deviceId) {
		this.userId = userId;
		this.role = role;
		this.deviceId = deviceId;
		this.active = true;
		this.lastSeenAt = Instant.now();
	}

	public void deactivate() {
		this.active = false;
	}

	public UUID getId() {
		return id;
	}

	public UUID getUserId() {
		return userId;
	}

	public UUID getConjuntoId() {
		return conjuntoId;
	}

	public String getRole() {
		return role;
	}

	public String getFcmToken() {
		return fcmToken;
	}

	public String getDeviceId() {
		return deviceId;
	}

	public String getPlatform() {
		return platform;
	}

	public boolean isActive() {
		return active;
	}

	public Instant getLastSeenAt() {
		return lastSeenAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}

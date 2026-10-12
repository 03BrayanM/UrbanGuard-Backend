package co.edu.unicauca.notification_service.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.notification_service.client.CommunityClient;
import co.edu.unicauca.notification_service.client.IdentityClient;
import co.edu.unicauca.notification_service.dto.DeregisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.dto.RegisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.entity.DeviceToken;
import co.edu.unicauca.notification_service.exception.ApiException;
import co.edu.unicauca.notification_service.repository.DeviceTokenRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registro de tokens FCM. El contexto (usuario, rol, conjunto) se resuelve
 * siempre del lado del servidor: el {@code user_id} sale de identity-service
 * y el (conjunto, rol) de la membresía vigente en community-service. El
 * {@code conjuntoId} del body es solo un selector validado, nunca contexto
 * confiado.
 */
@Service
public class DeviceTokenService {

	private final DeviceTokenRepository tokens;
	private final IdentityClient identity;
	private final CommunityClient community;

	public DeviceTokenService(DeviceTokenRepository tokens, IdentityClient identity, CommunityClient community) {
		this.tokens = tokens;
		this.identity = identity;
		this.community = community;
	}

	/**
	 * Upsert por par {@code (fcm_token, conjunto_id)}. Si el token ya existe
	 * con otro usuario (teléfono compartido), se reasigna y se reactiva.
	 *
	 * <p>Carrera concurrente: el UNIQUE es el candado final. El perdedor falla
	 * en el commit con 409 (vía {@code GlobalExceptionHandler}) y la app
	 * reintenta el registro, que entonces reasigna la fila ganadora.
	 */
	@Transactional
	public void register(RegisterDeviceTokenRequest request, String originalJwt) {
		UUID userId = identity.currentUserId(originalJwt);
		String role = deviceRole(request.conjuntoId(), originalJwt);
		tokens.findByFcmTokenAndConjuntoId(request.fcmToken(), request.conjuntoId())
				.ifPresentOrElse(
						existing -> existing.reassign(userId, role, request.deviceId()),
						() -> tokens.save(DeviceToken.register(
								userId, request.conjuntoId(), role, request.fcmToken(), request.deviceId())));
	}

	/**
	 * Desactiva el token solo si pertenece al usuario del JWT. Si no existe o
	 * es ajeno responde igual (sin revelar existencia).
	 */
	@Transactional
	public void deregister(DeregisterDeviceTokenRequest request, String originalJwt) {
		UUID userId = identity.currentUserId(originalJwt);
		List<DeviceToken> owned = tokens.findByFcmTokenAndUserIdAndActiveTrue(request.fcmToken(), userId);
		owned.forEach(DeviceToken::deactivate);
	}

	/**
	 * Rol que se persiste con el token: el de la membresía vigente, o
	 * {@link DeviceToken#PROVISIONAL_ROLE} si el usuario solo tiene una
	 * solicitud de vinculación pendiente en ese conjunto. Cualquier otro caso
	 * es 403.
	 */
	private String deviceRole(UUID conjuntoId, String originalJwt) {
		CommunityClient.CommunityContext context = community.context(originalJwt);
		Optional<String> membershipRole = context.memberships().stream()
				.filter(membership -> conjuntoId.equals(membership.id()))
				.map(CommunityClient.MembershipView::role)
				.filter(DeviceToken::isBusinessRole)
				.findFirst();
		if (membershipRole.isPresent()) {
			return membershipRole.get();
		}
		// Todavía no es miembro: se admite el token como provisional solo si
		// tiene una solicitud de vinculación pendiente, para poder darle el
		// feedback de la decisión. El rol PENDING lo deja fuera de los envíos
		// por rol y por conjunto hasta que sea aprobado.
		if (context.hasPendingRequestFor(conjuntoId)) {
			return DeviceToken.PROVISIONAL_ROLE;
		}
		throw new ApiException(HttpStatus.FORBIDDEN, "El usuario no pertenece al conjunto indicado");
	}
}

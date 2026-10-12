package co.edu.unicauca.notification_service.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.DeviceToken;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, UUID> {

	Optional<DeviceToken> findByFcmTokenAndConjuntoId(String fcmToken, UUID conjuntoId);

	List<DeviceToken> findByFcmTokenAndUserIdAndActiveTrue(String fcmToken, UUID userId);

	List<DeviceToken> findByConjuntoIdAndUserIdInAndActiveTrue(UUID conjuntoId, List<UUID> userIds);

	List<DeviceToken> findByConjuntoIdAndRoleAndActiveTrue(UUID conjuntoId, String role);

	/**
	 * Destinatarios de un envío a todo el conjunto. Exige roles de negocio: un
	 * token provisional (solicitud aún sin resolver) no debe recibir avisos
	 * dirigidos a los miembros.
	 */
	List<DeviceToken> findByConjuntoIdAndRoleInAndActiveTrue(UUID conjuntoId, Collection<String> roles);
}

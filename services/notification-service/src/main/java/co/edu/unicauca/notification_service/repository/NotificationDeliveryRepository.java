package co.edu.unicauca.notification_service.repository;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.NotificationDelivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, UUID> {

	@Query("select d.tokenId from NotificationDelivery d where d.eventId = :eventId and d.status = 'SENT'")
	List<UUID> findSentTokenIdsByEventId(UUID eventId);
}

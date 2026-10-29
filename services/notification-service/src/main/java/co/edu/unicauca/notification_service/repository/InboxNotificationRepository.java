package co.edu.unicauca.notification_service.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.notification_service.entity.InboxNotification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InboxNotificationRepository extends JpaRepository<InboxNotification, UUID> {

	@Query("""
			SELECT n FROM InboxNotification n
			WHERE n.complexId = :complexId
			  AND ((n.userId = :userId) OR (n.role = :role AND n.userId IS NULL) OR (n.userId IS NULL AND n.role IS NULL))
			ORDER BY n.createdAt DESC
			""")
	Page<InboxNotification> findForUser(@Param("complexId") UUID complexId, @Param("userId") UUID userId,
			@Param("role") String role, Pageable pageable);

	@Query("""
			SELECT n FROM InboxNotification n
			WHERE n.complexId = :complexId
			  AND n.readAt IS NULL
			  AND ((n.userId = :userId) OR (n.role = :role AND n.userId IS NULL) OR (n.userId IS NULL AND n.role IS NULL))
			ORDER BY n.createdAt DESC
			""")
	Page<InboxNotification> findUnreadForUser(@Param("complexId") UUID complexId, @Param("userId") UUID userId,
			@Param("role") String role, Pageable pageable);

	@Query("""
			SELECT COUNT(n) FROM InboxNotification n
			WHERE n.complexId = :complexId
			  AND n.readAt IS NULL
			  AND ((n.userId = :userId) OR (n.role = :role AND n.userId IS NULL) OR (n.userId IS NULL AND n.role IS NULL))
			""")
	long countUnread(@Param("complexId") UUID complexId, @Param("userId") UUID userId, @Param("role") String role);

	Optional<InboxNotification> findByIdAndComplexId(UUID id, UUID complexId);

	@Modifying
	@Query("""
			UPDATE InboxNotification n SET n.readAt = :now
			WHERE n.complexId = :complexId
			  AND n.readAt IS NULL
			  AND ((n.userId = :userId) OR (n.role = :role AND n.userId IS NULL) OR (n.userId IS NULL AND n.role IS NULL))
			""")
	int markAllRead(@Param("complexId") UUID complexId, @Param("userId") UUID userId, @Param("role") String role,
			@Param("now") Instant now);
}

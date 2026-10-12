package co.edu.unicauca.notification_service.repository;

import java.util.UUID;

import co.edu.unicauca.notification_service.entity.ProcessedEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, UUID> {
}

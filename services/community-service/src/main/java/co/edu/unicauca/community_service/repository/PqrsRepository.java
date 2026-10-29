package co.edu.unicauca.community_service.repository;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.Pqrs;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PqrsRepository extends JpaRepository<Pqrs, UUID> {
}

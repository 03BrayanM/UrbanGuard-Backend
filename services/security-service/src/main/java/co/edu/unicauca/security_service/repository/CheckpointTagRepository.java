package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.CheckpointTagAssignment;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckpointTagRepository extends JpaRepository<CheckpointTagAssignment, UUID> {
    Optional<CheckpointTagAssignment> findByCheckpoint_IdAndUnassignedAtIsNull(UUID checkpointId);
}

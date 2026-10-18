package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.Checkpoint;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface CheckpointRepository extends JpaRepository<Checkpoint, UUID> {
    List<Checkpoint> findByComplexIdOrderByNameAscIdAsc(UUID complexId);
    List<Checkpoint> findByComplexIdAndActiveOrderByNameAscIdAsc(UUID complexId, boolean active);
    Optional<Checkpoint> findByIdAndComplexId(UUID id, UUID complexId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Checkpoint> findLockedByIdAndComplexId(UUID id, UUID complexId);
}

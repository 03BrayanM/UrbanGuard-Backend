package co.edu.unicauca.community_service.repository;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinCodeStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JoinCodeRepository extends JpaRepository<JoinCode, UUID> {
    Optional<JoinCode> findByComplex_IdAndStatus(UUID complexId, JoinCodeStatus status);
    boolean existsByCodeHash(String codeHash);
}

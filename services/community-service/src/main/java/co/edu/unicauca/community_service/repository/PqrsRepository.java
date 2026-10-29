package co.edu.unicauca.community_service.repository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PqrsRepository extends JpaRepository<Pqrs, UUID> {
    List<Pqrs> findByComplex_IdAndAuthorIdOrderByCreatedAtDescIdDesc(UUID complexId, UUID authorId);
    List<Pqrs> findByComplex_IdAndAuthorIdAndStatusOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsStatus status);
    List<Pqrs> findByComplex_IdAndAuthorIdAndTypeOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsType type);
    List<Pqrs> findByComplex_IdAndAuthorIdAndStatusAndTypeOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsStatus status, PqrsType type);
    Optional<Pqrs> findByIdAndComplex_IdAndAuthorId(UUID id, UUID complexId, UUID authorId);
}

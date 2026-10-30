package co.edu.unicauca.community_service.repository;

import java.util.UUID;
import java.util.List;
import java.util.Optional;

import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PqrsRepository extends JpaRepository<Pqrs, UUID> {
    List<Pqrs> findByComplex_IdAndAuthorIdOrderByCreatedAtDescIdDesc(UUID complexId, UUID authorId);
    List<Pqrs> findByComplex_IdAndAuthorIdAndStatusOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsStatus status);
    List<Pqrs> findByComplex_IdAndAuthorIdAndTypeOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsType type);
    List<Pqrs> findByComplex_IdAndAuthorIdAndStatusAndTypeOrderByCreatedAtDescIdDesc(
            UUID complexId, UUID authorId, PqrsStatus status, PqrsType type);

    Optional<Pqrs> findByIdAndComplex_Id(UUID id, UUID complexId);

    Optional<Pqrs> findByIdAndComplex_IdAndAuthorId(UUID id, UUID complexId, UUID authorId);

    /**
     * Bandeja administrativa: todas las PQRS del conjunto, con filtros
     * opcionales y ordenadas por última modificación. El {@code coalesce}
     * cubre filas antiguas que aún no tienen {@code updated_at}.
     */
    @Query("""
            select p
            from Pqrs p
            where p.complex.id = :complexId
              and (:status is null or p.status = :status)
              and (:type is null or p.type = :type)
            order by coalesce(p.updatedAt, p.createdAt) desc, p.id desc
            """)
    List<Pqrs> findForAdmin(@Param("complexId") UUID complexId,
            @Param("status") PqrsStatus status, @Param("type") PqrsType type);

    /**
     * Bloquea la fila para que dos administradores no apliquen transiciones
     * concurrentes sobre la misma PQRS.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pqrs p where p.id = :pqrsId and p.complex.id = :complexId")
    Optional<Pqrs> findForUpdate(@Param("pqrsId") UUID pqrsId, @Param("complexId") UUID complexId);
}

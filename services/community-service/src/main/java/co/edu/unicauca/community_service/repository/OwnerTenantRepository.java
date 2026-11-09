package co.edu.unicauca.community_service.repository;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.OwnerTenant;
import co.edu.unicauca.community_service.entity.ResidentType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OwnerTenantRepository extends JpaRepository<OwnerTenant, UUID> {

    boolean existsByUnit_IdAndTypeAndActiveTrue(UUID unitId, ResidentType type);

    boolean existsByUnit_IdAndDocumentoAndTypeAndActiveTrue(
            UUID unitId, String documento, ResidentType type);

    @Query("""
            select resident
            from OwnerTenant resident
            join fetch resident.unit unit
            where resident.complex.id = :complexId
              and resident.active = true
            order by unit.identifier asc, resident.id asc
            """)
    List<OwnerTenant> findActiveByComplexId(@Param("complexId") UUID complexId);

    @Query("""
            select resident
            from OwnerTenant resident
            join fetch resident.unit unit
            where resident.complex.id = :complexId
              and resident.active = :active
            order by unit.identifier asc, resident.id asc
            """)
    List<OwnerTenant> findByComplexIdAndActive(
            @Param("complexId") UUID complexId, @Param("active") boolean active);

    @Query("""
            select resident
            from OwnerTenant resident
            join fetch resident.unit unit
            where resident.complex.id = :complexId
            order by unit.identifier asc, resident.id asc
            """)
    List<OwnerTenant> findAllByComplexId(@Param("complexId") UUID complexId);

    @Query("""
            select resident
            from OwnerTenant resident
            join fetch resident.unit unit
            where resident.id = :residentId
              and resident.complex.id = :complexId
              and resident.unit.id = :unitId
            """)
    Optional<OwnerTenant> findByIdAndComplexIdAndUnitId(
            @Param("residentId") UUID residentId,
            @Param("complexId") UUID complexId,
            @Param("unitId") UUID unitId);
}

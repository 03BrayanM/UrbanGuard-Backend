package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.PackageDelivery;
import co.edu.unicauca.security_service.entity.PackageStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PackageDeliveryRepository extends JpaRepository<PackageDelivery, UUID> {
    List<PackageDelivery> findByComplexIdOrderByReceivedAtDesc(UUID complexId);
    Optional<PackageDelivery> findByIdAndComplexId(UUID id, UUID complexId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PackageDelivery p where p.id = :id and p.complexId = :complexId")
    Optional<PackageDelivery> findLocked(@Param("id") UUID id, @Param("complexId") UUID complexId);

    List<PackageDelivery> findByComplexIdAndStatusOrderByReceivedAtDesc(UUID complexId, PackageStatus status);
}

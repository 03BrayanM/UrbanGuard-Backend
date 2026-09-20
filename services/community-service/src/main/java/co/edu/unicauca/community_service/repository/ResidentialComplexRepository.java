package co.edu.unicauca.community_service.repository;

import co.edu.unicauca.community_service.entity.ResidentialComplex;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface ResidentialComplexRepository extends JpaRepository<ResidentialComplex, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ResidentialComplex c where c.id = :id")
    Optional<ResidentialComplex> findByIdForUpdate(UUID id);

    Optional<ResidentialComplex> findByNameAndAddressAndCity(String name, String address, String city);
}

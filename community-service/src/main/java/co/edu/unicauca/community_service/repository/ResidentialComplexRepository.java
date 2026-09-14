package co.edu.unicauca.community_service.repository;

import co.edu.unicauca.community_service.entity.ResidentialComplex;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ResidentialComplexRepository extends JpaRepository<ResidentialComplex, UUID> {
}

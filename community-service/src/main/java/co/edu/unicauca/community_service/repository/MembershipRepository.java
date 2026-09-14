package co.edu.unicauca.community_service.repository;

import co.edu.unicauca.community_service.entity.Membership;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
}

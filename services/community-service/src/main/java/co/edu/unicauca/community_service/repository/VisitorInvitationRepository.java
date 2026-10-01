package co.edu.unicauca.community_service.repository;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.VisitorInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VisitorInvitationRepository extends JpaRepository<VisitorInvitation, UUID> {
}

package co.edu.unicauca.community_service.repository;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.PqrsStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PqrsStatusHistoryRepository extends JpaRepository<PqrsStatusHistory, UUID> {
    List<PqrsStatusHistory> findByPqrsIdOrderByCreatedAtAscIdAsc(UUID pqrsId);
}

package co.edu.unicauca.security_service.entity;

import co.edu.unicauca.security_service.dto.request.CreatePatrolReportRequest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PatrolReportCategoryMappingTest {
    @Test
    void preservesCategoryAcrossRequestAndPersistenceMappings() {
        UUID complexId = UUID.randomUUID();
        UUID guardId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID checkpointId = UUID.randomUUID();
        Instant reportedAt = Instant.parse("2026-10-19T12:00:00Z");

        assertThat(new CreatePatrolReportRequest("Description", executionId, checkpointId).category())
                .isEqualTo("OTHER");
        assertThat(new CreatePatrolReportRequest("Description", "SECURITY", executionId, checkpointId).category())
                .isEqualTo("SECURITY");

        PatrolReport report = new PatrolReport(UUID.randomUUID(), complexId, guardId, "SECURITY",
                "Description", reportedAt, executionId, UUID.randomUUID(), checkpointId,
                "asset", "public-id", "image", "authenticated", "png", 100, 10, 10);
        PatrolReportEntity entity = new PatrolReportEntity(report);

        assertThat(entity.category).isEqualTo("SECURITY");
        assertThat(entity.toDomain().category()).isEqualTo("SECURITY");
        assertThat(report.view().category()).isEqualTo("SECURITY");
    }
}

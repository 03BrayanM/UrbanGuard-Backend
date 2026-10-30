package co.edu.unicauca.security_service.entity;

import java.time.Instant;
import java.util.UUID;

public record PatrolReport(UUID id, UUID complexId, UUID guardId, String category, String description, Instant reportedAt,
        UUID executionId, UUID occurrenceId, UUID checkpointId, String assetId, String publicId,
        String resourceType, String deliveryType, String format, long bytes, int width, int height) {
    public View view() {
        return new View(id, complexId, guardId, null, category, description, reportedAt, executionId, checkpointId, true);
    }

    public record View(UUID reportId, UUID complexId, UUID guardId, String guardName, String category, String description,
            Instant reportedAt, UUID executionId, UUID checkpointId, boolean hasImage) {
        public View withGuardName(String name) {
            return new View(reportId, complexId, guardId, name, category, description, reportedAt,
                    executionId, checkpointId, hasImage);
        }
    }

    public record ImageAccess(String url, Instant expiresAt) { }
}

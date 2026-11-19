package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PatrolShiftIncidentResponse(UUID reportId, String category, String description,
        Instant reportedAt, String guardName) {}

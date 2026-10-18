package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record CurrentTag(UUID assignmentId, String uid, Instant assignedAt) {}

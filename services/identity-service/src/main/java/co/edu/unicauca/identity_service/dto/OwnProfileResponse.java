package co.edu.unicauca.identity_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record OwnProfileResponse(UUID id, String name, String profilePhotoUrl,
        Instant profilePhotoExpiresAt) { }

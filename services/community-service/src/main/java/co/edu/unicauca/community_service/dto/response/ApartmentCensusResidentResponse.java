package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.ResidentType;

public record ApartmentCensusResidentResponse(
        UUID userId,
        UUID ownerTenantId,
        UUID membershipId,
        String fullName,
        ResidentType type,
        boolean active) {
}

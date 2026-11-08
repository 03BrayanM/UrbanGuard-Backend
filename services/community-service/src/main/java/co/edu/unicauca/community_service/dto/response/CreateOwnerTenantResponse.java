package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.ResidentType;

public record CreateOwnerTenantResponse(
        UUID id,
        UUID unitId,
        String unitIdentifier,
        ResidentType type,
        String fullName) {
}

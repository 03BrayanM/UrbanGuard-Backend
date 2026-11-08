package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

public record CreateUnitResponse(UUID id, String identifier, Integer numberOfUnits) {
}

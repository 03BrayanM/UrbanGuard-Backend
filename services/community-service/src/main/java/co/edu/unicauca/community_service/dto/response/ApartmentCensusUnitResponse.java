package co.edu.unicauca.community_service.dto.response;

import java.util.List;
import java.util.UUID;

public record ApartmentCensusUnitResponse(
        UUID id, String identifier, List<ApartmentCensusResidentResponse> residents) {
}

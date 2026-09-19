package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;
import java.util.List;

public record ComplexLookupResponse(UUID id, String name, String address, String city, Integer numberOfUnits,
        List<UnitLookupResponse> units) {
}

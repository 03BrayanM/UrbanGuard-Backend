package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

import co.edu.unicauca.community_service.entity.MembershipRole;

public record ComplexSummaryResponse(
        UUID id,
        String name,
        String address,
        String city,
        Integer numberOfUnits,
        MembershipRole role,
        String unit) {
}

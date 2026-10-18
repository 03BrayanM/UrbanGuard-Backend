package co.edu.unicauca.community_service.dto.response;

import java.util.UUID;

public record MembershipAuthorizationResponse(UUID actorUserId, boolean authorized) {
}

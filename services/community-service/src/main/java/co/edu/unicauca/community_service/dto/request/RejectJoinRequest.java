package co.edu.unicauca.community_service.dto.request;

import jakarta.validation.constraints.Size;

public record RejectJoinRequest(@Size(max = 500) String reason) {
}

package co.edu.unicauca.notification_service.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterDeviceTokenRequest(
		@NotBlank @Size(max = 512) String fcmToken,
		@Size(max = 128) String deviceId,
		@NotNull UUID conjuntoId) {
}

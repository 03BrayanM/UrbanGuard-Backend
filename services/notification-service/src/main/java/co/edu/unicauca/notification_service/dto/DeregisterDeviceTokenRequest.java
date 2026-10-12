package co.edu.unicauca.notification_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeregisterDeviceTokenRequest(
		@NotBlank @Size(max = 512) String fcmToken) {
}

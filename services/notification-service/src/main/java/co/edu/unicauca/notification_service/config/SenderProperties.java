package co.edu.unicauca.notification_service.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.sender")
public record SenderProperties(
		// FCM sendEach acepta como máximo 500 mensajes por lote.
		@Min(1) @Max(500) int batchSize) {
}

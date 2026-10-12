package co.edu.unicauca.notification_service.config;

import java.time.Duration;
import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.rabbit")
public record RabbitProperties(
		@NotBlank String exchange,
		@NotBlank String queue,
		@NotEmpty List<String> bindingKeys,
		@NotBlank String deadLetterExchange,
		@NotBlank String deadLetterQueue,
		@Min(1) int retryMaxAttempts,
		@NotNull Duration retryInitialInterval,
		@Min(1) double retryMultiplier,
		@NotNull Duration retryMaxInterval) {
}

package co.edu.unicauca.notification_service.config;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.community")
public record CommunityClientProperties(
		@NotNull URI baseUrl,
		@NotNull Duration connectTimeout,
		@NotNull Duration readTimeout) {
}

package co.edu.unicauca.notification_service.controller;

import co.edu.unicauca.notification_service.dto.DeregisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.dto.RegisterDeviceTokenRequest;
import co.edu.unicauca.notification_service.service.DeviceTokenService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Registro de tokens de dispositivo para push notifications. Solo usuarios
 * autenticados; la autorización es por datos (membresía vigente en el conjunto,
 * verificada contra community-service), no por el claim de rol del JWT — igual
 * que la resolución administrativa de community-service. Un JWT sin claim pero
 * con membresía real debe poder registrarse.
 */
@RestController
@RequestMapping("/api/notifications/device-token")
public class DeviceTokenController {

	private final DeviceTokenService service;

	public DeviceTokenController(DeviceTokenService service) {
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	public void register(@Valid @RequestBody RegisterDeviceTokenRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		service.register(request, jwt.getTokenValue());
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	public void deregister(@Valid @RequestBody DeregisterDeviceTokenRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		service.deregister(request, jwt.getTokenValue());
	}
}

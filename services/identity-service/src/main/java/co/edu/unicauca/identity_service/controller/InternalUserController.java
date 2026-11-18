package co.edu.unicauca.identity_service.controller;

import co.edu.unicauca.identity_service.config.InternalAuthProperties;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.RolePromotionRequest;
import co.edu.unicauca.identity_service.service.UserService;
import co.edu.unicauca.identity_service.validation.UserIdValidator;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import java.util.UUID;
import co.edu.unicauca.identity_service.dto.UserResponse;
import org.springframework.web.bind.annotation.RestController;

/** Endpoints S2S protegidos por el secreto compartido del backend. */
@RestController
@RequestMapping("/api/users")
public class InternalUserController {

	private final UserService userService;
	private final InternalAuthProperties internalAuth;

	public InternalUserController(UserService userService, InternalAuthProperties internalAuth) {
		this.userService = userService;
		this.internalAuth = internalAuth;
	}

	@PutMapping("/{userId}/rol")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void promoteRole(@PathVariable String userId,
			@Valid @RequestBody RolePromotionRequest request,
			@RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
		internalAuth.requireValidKey(internalKey);
		userService.promoteRole(UserIdValidator.validate(userId), request.rol());
	}

	/**
	 * Provisión de personal del conjunto (vigilante). El nombre visible en Auth0
	 * es "nombres apellidos" y la password es el telefono. Idempotente por email.
	 */
	@PostMapping("/staff")
	@ResponseStatus(HttpStatus.CREATED)
	public UserResponse createStaff(@Valid @RequestBody CreateUserRequest request,
			@RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
		internalAuth.requireValidKey(internalKey);
		return userService.createStaffUser(request);
	}

	@GetMapping("/internal/{publicId}")
	public UserResponse getByPublicId(@PathVariable UUID publicId,
			@RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
		internalAuth.requireValidKey(internalKey);
		return userService.getByPublicId(publicId);
	}

	/**
	 * Desactivación S2S por UUID interno. La usa community-service como
	 * compensación al dar de alta personal: la autorización es el secreto
	 * compartido, nunca el rol global del administrador que originó la operación.
	 */
	@DeleteMapping("/internal/{publicId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deactivateByPublicId(@PathVariable UUID publicId,
			@RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
		internalAuth.requireValidKey(internalKey);
		userService.deactivateByPublicId(publicId);
	}
}

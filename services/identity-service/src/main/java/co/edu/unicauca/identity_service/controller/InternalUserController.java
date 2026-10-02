package co.edu.unicauca.identity_service.controller;

import co.edu.unicauca.identity_service.config.InternalAuthProperties;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.RolePromotionRequest;
import co.edu.unicauca.identity_service.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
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
        requireInternalKey(internalKey);
        userService.promoteRole(userId, request.rol());
    }

    /**
     * Provisión de personal del conjunto (vigilante). El nombre visible en Auth0
     * es "nombres apellidos" y la password es el telefono. Idempotente por email.
     */
    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createStaff(@Valid @RequestBody CreateUserRequest request,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        requireInternalKey(internalKey);
        return userService.createStaffUser(request);
    }

    @GetMapping("/internal/{publicId}")
    public UserResponse getByPublicId(@PathVariable UUID publicId,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        requireInternalKey(internalKey);
        return userService.getByPublicId(publicId);
    }

    private void requireInternalKey(String internalKey) {
        String secret = internalAuth.sharedSecret();
        if (secret == null || secret.isBlank() || !secret.equals(internalKey)) {
            throw new AccessDeniedException("Llamada interna no autorizada");
        }
    }
}

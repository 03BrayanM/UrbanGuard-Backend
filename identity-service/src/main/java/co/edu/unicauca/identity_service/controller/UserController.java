package co.edu.unicauca.identity_service.controller;

import java.util.List;

import co.edu.unicauca.identity_service.config.ClaimsProperties;
import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.enums.Rol;
import co.edu.unicauca.identity_service.security.Claims;
import co.edu.unicauca.identity_service.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints de User Service — solo los que el dominio necesita (sección 11).
 * <dl>
 *   <dt>{@code POST /api/users}</dt>
 *   <dd>Provisión (HU-039). Solo ADMIN o M2M con scope {@code write:users}
 *       (Resident Service invoca tras aprobar la vinculación).</dd>
 *   <dt>{@code GET/PUT/PATCH/DELETE /api/users/{userId}}</dt>
 *   <dd>Lectura, edición (HU-005) y desactivación (HU-006), rol ADMIN y
 *       siempre dentro de su propio conjunto (aislamiento §23, validado en el service).</dd>
 * </dl>
 * El controller no contiene lógica de negocio: valida y delega en {@link UserService}.
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final ClaimsProperties claimsProperties;

    public UserController(UserService userService, ClaimsProperties claimsProperties) {
        this.userService = userService;
        this.claimsProperties = claimsProperties;
    }

    /** Provisión invocada por Resident Service / admins (HU-039, lado receptor). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SCOPE_write:users')")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.provision(request);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable("userId") String userId) {
        return userService.get(actorConjunto(jwt), userId);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> list(@AuthenticationPrincipal Jwt jwt,
                                   @RequestParam(name = "rol", required = false) Rol rol) {
        return userService.list(actorConjunto(jwt), rol);
    }

    /** HU-005 vía PUT: fija el estado destino completo (idempotente). */
    @PutMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse update(@AuthenticationPrincipal Jwt jwt,
                               @PathVariable("userId") String userId,
                               @Valid @RequestBody UpdateUserRequest request) {
        return userService.update(request, actorConjunto(jwt), userId, false);
    }

    /** HU-005 vía PATCH: actualización parcial. */
    @PatchMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse patch(@AuthenticationPrincipal Jwt jwt,
                              @PathVariable("userId") String userId,
                              @RequestBody UpdateUserRequest request) {
        return userService.update(request, actorConjunto(jwt), userId, true);
    }

    /** HU-006: soft delete / desactivación de cuenta. */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable("userId") String userId) {
        userService.deactivate(actorConjunto(jwt), userId);
    }

    /**
     * El conjunto del actor se toma del JWT (claim citable y verificable), nunca de
     * un valor del cliente. Si el token no lo trae, se niega el acceso (403).
     */
    private Long actorConjunto(Jwt jwt) {
        Long conjuntoId = Claims.conjuntoId(jwt, claimsProperties);
        if (conjuntoId == null) {
            throw new AccessDeniedException("El token no incluye el conjunto_id del usuario");
        }
        return conjuntoId;
    }
}
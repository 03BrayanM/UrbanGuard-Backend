package co.edu.unicauca.identity_service.controller;

import java.util.List;

import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints de Identity Service — usuario puro (sección 11).
 * <dl>
 *   <dt>{@code POST /api/users}</dt>
 *   <dd>Provisión (HU-039). Solo ADMIN o M2M con scope {@code write:users}
 *       (Resident Service invoca tras aprobar la vinculación).</dd>
 *   <dt>{@code GET /api/users}, {@code GET /api/users/{userId}}</dt>
 *   <dd>Lectura administrativa (rol ADMIN).</dd>
 *   <dt>{@code DELETE /api/users/{userId}}</dt>
 *   <dd>Desactivación (HU-006), rol ADMIN.</dd>
 *   <dt>{@code GET/PUT /api/users/me}</dt>
 *   <dd>Perfil propio (JIT lazy provisioning). Cualquier rol autenticado; el
 *       {@code userId} sale SIEMPRE del {@code sub} del JWT, no de parámetros.</dd>
 * </dl>
 * El controller no contiene lógica de negocio: valida y delega en {@link UserService}.
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** Provisión invocada por Resident Service / admins (HU-039, lado receptor). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SCOPE_write:users')")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.provision(request);
    }

    /**
     * Perfil propio (Self-Healing via JIT Lazy Provisioning). Cualquier rol
     * autenticado puede llamarlo: no depende del claim de rol. El {@code userId}
     * sale SIEMPRE del {@code sub} del JWT validado localmente.
     * Si el registro no existe, se crea en el momento con nombres/apellidos/
     * telefono en NULL y se devuelve el perfil recién creado.
     */
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public UserResponse getMe(@AuthenticationPrincipal Jwt jwt) {
        return userService.getMe(jwt);
    }

    /**
     * Actualización parcial del perfil propio. Cualquier rol autenticado, pero
     * SOLO puede modificar su propio registro ({@code userId} del JWT).
     * Campos editables: nombres, apellidos, telefono (todos opcionales).
     */
    @PutMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public UserResponse updateMe(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateUserRequest request) {
        return userService.updateMe(jwt, request);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse get(@PathVariable("userId") String userId) {
        return userService.get(userId);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> list() {
        return userService.list();
    }

    /** HU-006: soft delete / desactivación de cuenta. */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable("userId") String userId) {
        userService.deactivate(userId);
    }
}
package co.edu.unicauca.identity_service.controller;

import java.util.List;

import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.PasswordChangeTicketResponse;
import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
import co.edu.unicauca.identity_service.dto.CurrentUserResponse;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 *   <dd>Provisión (HU-039). Solo ADMIN, SUPERADMIN o M2M con scope {@code write:users}
 *       (Resident Service invoca tras aprobar la vinculación).</dd>
 *   <dt>{@code GET /api/users}, {@code GET /api/users/{userId}}</dt>
 *   <dd>Lectura administrativa (rol ADMIN o SUPERADMIN de plataforma).</dd>
 *   <dt>{@code GET /api/users/me}</dt>
 *   <dd>Identidad actual desde JWT, con JIT y UUID interno.</dd>
 *   <dt>{@code POST /api/users/me/password-change}</dt>
 *   <dd>Generación de ticket Auth0 para cambio seguro de contraseña (con auth_time reciente).</dd>
 *   <dt>{@code DELETE /api/users/{userId}}</dt>
 *   <dd>Desactivación (HU-006), rol ADMIN o SUPERADMIN.</dd>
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

    /** Provisión invocada por Resident Service / admins / superadmins (HU-039, lado receptor). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPERADMIN') or hasAuthority('SCOPE_write:users')")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.provision(request);
    }

    /** Identidad del portador del JWT; no acepta un selector de usuario. */
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public CurrentUserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return new CurrentUserResponse(userService.resolveAuthenticatedSubject(jwt.getSubject()));
    }

    /**
     * Genera un ticket de cambio de contraseña para el usuario autenticado.
     * Retorna 200 con {"url": "..."} y Cache-Control: no-store para evitar almacenamiento de la credencial.
     */
    @PostMapping("/me/password-change")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<PasswordChangeTicketResponse> createPasswordChangeTicket(@AuthenticationPrincipal Jwt jwt) {
        String ticketUrl = userService.createPasswordChangeTicket(jwt);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PasswordChangeTicketResponse(ticketUrl));
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPERADMIN')")
    public UserResponse get(@PathVariable("userId") String userId) {
        return userService.get(userId);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPERADMIN')")
    public List<UserResponse> list() {
        return userService.list();
    }

    /** HU-006: soft delete / desactivación de cuenta. */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN') or hasRole('SUPERADMIN')")
    public void delete(@PathVariable("userId") String userId) {
        userService.deactivate(userId);
    }
}

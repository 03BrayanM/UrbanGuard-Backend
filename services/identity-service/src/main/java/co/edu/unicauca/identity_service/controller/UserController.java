package co.edu.unicauca.identity_service.controller;

import java.util.List;

import co.edu.unicauca.identity_service.dto.CreateUserRequest;
import co.edu.unicauca.identity_service.dto.PasswordChangeTicketResponse;
import co.edu.unicauca.identity_service.dto.CurrentUserResponse;
import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.dto.OwnProfileResponse;
import co.edu.unicauca.identity_service.exception.ProfilePhotoException;
import co.edu.unicauca.identity_service.service.ProfilePhotoService;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.http.MediaType;

/**
 * Endpoints de Identity Service — usuario puro (sección 11).
 * <dl>
 *   <dt>{@code POST /api/users}</dt>
 *   <dd>Provisión (HU-039). Solo SUPERADMIN o M2M con scope {@code write:users}
 *       (Resident Service invoca tras aprobar la vinculación).</dd>
 *   <dt>{@code GET /api/users}, {@code GET /api/users/{userId}}</dt>
 *   <dd>Lectura administrativa de plataforma: solo SUPERADMIN o M2M con scope
 *       {@code read:users}.</dd>
 *   <dt>{@code GET /api/users/me}</dt>
 *   <dd>Identidad actual desde JWT, con JIT y UUID interno.</dd>
 *   <dt>{@code POST /api/users/me/password-change}</dt>
 *   <dd>Generación de ticket Auth0 para cambio seguro de contraseña (con auth_time reciente).</dd>
 *   <dt>{@code DELETE /api/users/{userId}}</dt>
 *   <dd>Desactivación (HU-006): solo SUPERADMIN o M2M con scope {@code write:users}.
 *       El actor (sub del JWT) no puede desactivarse a sí mismo → 409.
 *       La compensación S2S de las altas de personal viaja por
 *       {@code DELETE /api/users/internal/{publicId}} (ver {@link InternalUserController}).</dd>
 *   <dt>{@code POST /api/users/{userId}/reactivate}</dt>
 *   <dd>Reactivación de una cuenta desactivada: solo SUPERADMIN (sin scope M2M).
 *       Auth0 primero ({@code blocked=false}), DB después ({@code activo=true}).</dd>
 * </dl>
 * El controller no contiene lógica de negocio: valida y delega en {@link UserService}.
 *
 * <p><strong>Regla de oro de autorización.</strong> El JWT autentica la identidad
 * ({@code sub}) y el atributo global de plataforma ({@code staff} →
 * {@code ROLE_SUPERADMIN}). Los roles de negocio —RESIDENT, GUARD, ADMIN— son
 * <em>contextuales por conjunto</em> y viven en las membresías de community-service;
 * este servicio nunca autoriza con ellos. Un ADMIN de un conjunto residencial no es
 * administrador de la plataforma y no puede listar, leer ni desactivar cuentas
 * globales.
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final ProfilePhotoService profilePhotos;

    public UserController(UserService userService, ProfilePhotoService profilePhotos) {
        this.userService = userService;
        this.profilePhotos = profilePhotos;
    }

    /** Provisión invocada por Resident Service / superadmins de plataforma (HU-039, lado receptor). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority('SCOPE_write:users')")
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.provision(request);
    }

    /** Identidad del portador del JWT; no acepta un selector de usuario. */
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public CurrentUserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return new CurrentUserResponse(userService.resolveAuthenticatedSubject(jwt.getSubject()));
    }

    @GetMapping("/me/profile")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OwnProfileResponse> profile(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profilePhotos.getProfile(jwt.getSubject()));
    }

    @PutMapping(value = "/me/profile-photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<OwnProfileResponse> replaceProfilePhoto(@AuthenticationPrincipal Jwt jwt,
            @RequestPart(value = "image", required = false) MultipartFile image,
            MultipartHttpServletRequest request) {
        if (request.getMultiFileMap().size() != 1 || request.getMultiFileMap().get("image") == null
                || request.getMultiFileMap().get("image").size() != 1 || !request.getParameterMap().isEmpty())
            throw new ProfilePhotoException(HttpStatus.BAD_REQUEST, "Se requiere una sola parte image");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profilePhotos.replacePhoto(jwt.getSubject(), image));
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
    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority('SCOPE_read:users')")
    public UserResponse get(@PathVariable("userId") String userId) {
        return userService.get(userId);
    }

    @GetMapping
    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority('SCOPE_read:users')")
    public List<UserResponse> list(@RequestParam(name = "estado", required = false) String estado) {
        return userService.list(estado);
    }

    /** HU-006: soft delete / desactivación de cuenta. El actor no puede desactivarse a sí mismo (409). */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority('SCOPE_write:users')")
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable("userId") String userId) {
        userService.deactivate(jwt.getSubject(), userId);
    }

    /** Reactivación de cuenta desactivada; solo SUPERADMIN de plataforma. */
    @PostMapping("/{userId}/reactivate")
    @PreAuthorize("hasRole('SUPERADMIN')")
    public UserResponse reactivate(@PathVariable("userId") String userId) {
        return userService.reactivate(userId);
    }
}

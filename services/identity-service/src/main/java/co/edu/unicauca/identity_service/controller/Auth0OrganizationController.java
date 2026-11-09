package co.edu.unicauca.identity_service.controller;

import co.edu.unicauca.identity_service.config.InternalAuthProperties;
import co.edu.unicauca.identity_service.dto.CreateOrganizationRequest;
import co.edu.unicauca.identity_service.dto.CreateOrganizationResponse;
import co.edu.unicauca.identity_service.service.Auth0OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints S2S para Auth0 Organizations. Los consumidores son solo servicios del
 * backend (community-service, llamada directa sin pasar por el gateway); por eso
 * además del JWT del usuario se exige el header {@code X-Internal-Key} con el
 * secreto compartido. El frontend jamás debe invocarlos.
 *
 * <p>El miembro creador y el borrador SIEMPRE salen del {@code sub} del JWT
 * portador, no de parámetros del cuerpo: imposible crear o eliminar en nombre de
 * otro usuario.
 */
@RestController
@RequestMapping("/api/auth0/organizations")
public class Auth0OrganizationController {

    private final Auth0OrganizationService service;
    private final InternalAuthProperties internalAuth;

    public Auth0OrganizationController(Auth0OrganizationService service, InternalAuthProperties internalAuth) {
        this.service = service;
        this.internalAuth = internalAuth;
    }

    /** Crea la org, agrega al portador del JWT como miembro y le asigna ADMIN. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateOrganizationResponse create(@Valid @RequestBody CreateOrganizationRequest request,
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        internalAuth.requireValidKey(internalKey);
        String organizationId = service.createForUser(jwt.getSubject(), request.name(), request.displayName());
        return new CreateOrganizationResponse(organizationId);
    }

    /** Compensación: elimina la org recién creada si falló la persistencia local. */
    @DeleteMapping("/{organizationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("organizationId") String organizationId,
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        internalAuth.requireValidKey(internalKey);
        service.delete(organizationId, jwt.getSubject());
    }

    @PostMapping("/{organizationId}/members")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addMember(@PathVariable String organizationId,
            @RequestBody AddOrganizationMemberRequest request,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        internalAuth.requireValidKey(internalKey);
        service.addMember(organizationId, request.userId(), request.rol(),
                Boolean.TRUE.equals(request.requireRole()));
    }

    @DeleteMapping("/{organizationId}/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(
            @PathVariable String organizationId,
            @PathVariable String userId,
            @RequestHeader(value = "X-Internal-Key", required = false) String internalKey) {
        internalAuth.requireValidKey(internalKey);
        service.removeMember(organizationId, userId);
    }

    /** {@code rol} opcional: si falta, identity asigna RESIDENT (compatibilidad). */
    private record AddOrganizationMemberRequest(String userId, String rol, Boolean requireRole) {
    }

}
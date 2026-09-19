package co.edu.unicauca.community_service.controller;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateJoinRequest;
import co.edu.unicauca.community_service.dto.request.RejectJoinRequest;
import co.edu.unicauca.community_service.dto.response.JoinRequestResponse;
import co.edu.unicauca.community_service.service.JoinRequestService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/community/solicitudes-vinculacion")
public class JoinRequestController {
    private final JoinRequestService service;

    public JoinRequestController(JoinRequestService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated() and !hasAnyRole('RESIDENT', 'GUARD', 'ADMIN')")
    public JoinRequestResponse create(@Valid @RequestBody CreateJoinRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.toResponse(service.create(request, jwt.getTokenValue()));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<JoinRequestResponse> list(@RequestParam(defaultValue = "PENDING") String estado,
            @AuthenticationPrincipal Jwt jwt) {
        if (!"PENDING".equalsIgnoreCase(estado)
                && !"APPROVED".equalsIgnoreCase(estado)
                && !"REJECTED".equalsIgnoreCase(estado)) {
            throw new co.edu.unicauca.community_service.exception.ApiException(
                    HttpStatus.BAD_REQUEST, "Estado no soportado");
        }
        return service.listForAdmin(estado, jwt.getTokenValue());
    }

    @PatchMapping("/{id}/aprobar")
    @PreAuthorize("isAuthenticated()")
    public JoinRequestResponse approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.toResponse(service.approve(id, jwt.getTokenValue(), jwt.getSubject()));
    }

    @PatchMapping("/{id}/rechazar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("isAuthenticated()")
    public void reject(@PathVariable UUID id, @Valid @RequestBody(required = false) RejectJoinRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        service.reject(id, jwt.getTokenValue(), request == null ? null : request.reason());
    }
}

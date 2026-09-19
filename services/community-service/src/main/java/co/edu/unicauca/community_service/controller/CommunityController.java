package co.edu.unicauca.community_service.controller;

import co.edu.unicauca.community_service.dto.response.CommunityMeResponse;
import co.edu.unicauca.community_service.dto.response.ComplexLookupResponse;
import co.edu.unicauca.community_service.service.JoinRequestService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/community")
public class CommunityController {
    private final JoinRequestService service;

    public CommunityController(JoinRequestService service) {
        this.service = service;
    }

    @GetMapping("/conjuntos/codigo/{codigo}")
    @PreAuthorize("isAuthenticated() and !hasAnyRole('RESIDENT', 'GUARD', 'ADMIN')")
    public ComplexLookupResponse lookup(@PathVariable String codigo) {
        return service.lookup(codigo);
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public CommunityMeResponse me(@AuthenticationPrincipal Jwt jwt) {
        return service.me(jwt.getTokenValue(), jwt.getSubject());
    }
}

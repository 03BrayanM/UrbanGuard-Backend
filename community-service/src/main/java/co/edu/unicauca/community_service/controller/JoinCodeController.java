package co.edu.unicauca.community_service.controller;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.response.JoinCodeResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.service.JoinCodeService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/join-codes")
public class JoinCodeController {
    private final JoinCodeService service;

    public JoinCodeController(JoinCodeService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<JoinCodeResponse> generate(@PathVariable UUID complexId,
            @RequestBody(required = false) String body, @AuthenticationPrincipal Jwt jwt) {
        if (body != null && !body.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La petición no admite cuerpo");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(service.generate(complexId, jwt.getTokenValue()));
    }
}

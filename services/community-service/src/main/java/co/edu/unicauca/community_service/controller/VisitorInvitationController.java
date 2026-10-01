package co.edu.unicauca.community_service.controller;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateVisitorInvitationRequest;
import co.edu.unicauca.community_service.dto.response.CreateVisitorInvitationResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.service.VisitorInvitationService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/complexes/{complexId}/visitor-invitations")
public class VisitorInvitationController {
    private final VisitorInvitationService service;
    private final StrictRequestParser parser;
    private final ObjectMapper objectMapper;

    public VisitorInvitationController(VisitorInvitationService service, StrictRequestParser parser,
            ObjectMapper objectMapper) {
        this.service = service;
        this.parser = parser;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<CreateVisitorInvitationResponse> create(@PathVariable UUID complexId,
            @RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        requireExactJsonTypes(body);
        CreateVisitorInvitationRequest request = parser.parse(body, CreateVisitorInvitationRequest.class);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(service.create(complexId, request, jwt.getTokenValue()));
    }

    private void requireExactJsonTypes(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()
                    || !root.path("visitorName").isString()
                    || !root.path("guestCount").isIntegralNumber()
                    || !root.path("visitDate").isString()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Tipos de datos inválidos");
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cuerpo de la petición inválido");
        }
    }
}

package co.edu.unicauca.community_service.controller;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateVisitorInvitationRequest;
import co.edu.unicauca.community_service.dto.response.CreateVisitorInvitationResponse;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationCodeResponse;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationResponse;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationError;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.dto.response.VisitorHistoryPageResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.exception.VisitorInvitationValidationException;
import co.edu.unicauca.community_service.service.VisitorInvitationQueryService;
import co.edu.unicauca.community_service.service.VisitorInvitationService;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationService;
import co.edu.unicauca.community_service.service.VisitorHistoryService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/complexes/{complexId}/visitor-invitations")
public class VisitorInvitationController {
    private final VisitorHistoryService historyService;
    private final VisitorInvitationService creationService;
    private final VisitorInvitationQueryService queryService;
    private final VisitorInvitationValidationService validationService;
    private final StrictRequestParser parser;
    private final ObjectMapper objectMapper;

    public VisitorInvitationController(VisitorInvitationService creationService,
            VisitorInvitationQueryService queryService, VisitorInvitationValidationService validationService,
            VisitorHistoryService historyService, StrictRequestParser parser, ObjectMapper objectMapper) {
        this.creationService = creationService;
        this.queryService = queryService;
        this.validationService = validationService;
        this.historyService = historyService;
        this.parser = parser;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/validation")
    public ResponseEntity<VisitorInvitationValidationResponse> validate(@PathVariable UUID complexId,
            @RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(validationService.validate(complexId, body, jwt.getTokenValue()));
    }

    @ExceptionHandler(VisitorInvitationValidationException.class)
    public ResponseEntity<VisitorInvitationValidationError> validationError(VisitorInvitationValidationException ex) {
        return ResponseEntity.status(ex.getStatus()).cacheControl(CacheControl.noStore())
                .body(new VisitorInvitationValidationError(ex.getReason(), ex.getMessage()));
    }

    @PostMapping
    public ResponseEntity<CreateVisitorInvitationResponse> create(@PathVariable UUID complexId,
            @RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        requireExactJsonTypes(body);
        CreateVisitorInvitationRequest request = parser.parse(body, CreateVisitorInvitationRequest.class);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(creationService.create(complexId, request, jwt.getTokenValue()));
    }

    @GetMapping
    public ResponseEntity<List<VisitorInvitationResponse>> list(@PathVariable UUID complexId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(queryService.list(complexId, jwt.getTokenValue()));
    }

    @GetMapping("/history")
    public ResponseEntity<VisitorHistoryPageResponse> history(@PathVariable UUID complexId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) java.time.LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(historyService.list(complexId, jwt.getTokenValue(),
                        jwt.getClaimAsString("https://urbanguard.com/rol"), from, to, page, size));
    }

    @GetMapping("/{invitationId}")
    public ResponseEntity<VisitorInvitationResponse> detail(@PathVariable UUID complexId,
            @PathVariable UUID invitationId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(queryService.detail(complexId, invitationId, jwt.getTokenValue()));
    }

    @GetMapping("/{invitationId}/code")
    public ResponseEntity<VisitorInvitationCodeResponse> code(@PathVariable UUID complexId,
            @PathVariable UUID invitationId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(queryService.code(complexId, invitationId, jwt.getTokenValue()));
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

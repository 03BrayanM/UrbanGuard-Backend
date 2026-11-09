package co.edu.unicauca.community_service.controller;

import java.util.UUID;
import java.util.List;

import co.edu.unicauca.community_service.dto.request.CreateGuardRequest;
import co.edu.unicauca.community_service.dto.response.CreateGuardResponse;
import co.edu.unicauca.community_service.dto.response.GuardMembershipResponse;
import co.edu.unicauca.community_service.service.GuardManagementService;
import co.edu.unicauca.community_service.service.GuardOnboardingService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/guards")
public class GuardController {

    private final GuardOnboardingService onboarding;
    private final GuardManagementService management;
    private final StrictRequestParser parser;

    public GuardController(
            GuardOnboardingService onboarding, GuardManagementService management, StrictRequestParser parser) {
        this.onboarding = onboarding;
        this.management = management;
        this.parser = parser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateGuardResponse create(@PathVariable UUID complexId, @RequestBody String body,
            @AuthenticationPrincipal Jwt jwt) {
        CreateGuardRequest request = parser.parse(body, CreateGuardRequest.class);
        return onboarding.create(complexId, request, jwt.getTokenValue());
    }

    @GetMapping
    public List<GuardMembershipResponse> list(
            @PathVariable UUID complexId,
            @RequestParam(required = false, defaultValue = "activos") String estado,
            @AuthenticationPrincipal Jwt jwt) {
        return management.list(complexId, estado, jwt.getTokenValue());
    }

    @DeleteMapping("/{membershipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(
            @PathVariable UUID complexId,
            @PathVariable UUID membershipId,
            @AuthenticationPrincipal Jwt jwt) {
        management.deactivate(complexId, membershipId, jwt.getTokenValue());
    }

    @PostMapping("/{membershipId}/reactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reactivate(
            @PathVariable UUID complexId,
            @PathVariable UUID membershipId,
            @AuthenticationPrincipal Jwt jwt) {
        management.reactivate(complexId, membershipId, jwt.getTokenValue());
    }
}

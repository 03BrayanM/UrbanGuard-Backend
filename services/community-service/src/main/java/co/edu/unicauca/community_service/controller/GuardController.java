package co.edu.unicauca.community_service.controller;

import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreateGuardRequest;
import co.edu.unicauca.community_service.dto.response.CreateGuardResponse;
import co.edu.unicauca.community_service.service.GuardOnboardingService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes/{complexId}/guards")
public class GuardController {

    private final GuardOnboardingService onboarding;
    private final StrictRequestParser parser;

    public GuardController(GuardOnboardingService onboarding, StrictRequestParser parser) {
        this.onboarding = onboarding;
        this.parser = parser;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateGuardResponse create(@PathVariable UUID complexId, @RequestBody String body,
            @AuthenticationPrincipal Jwt jwt) {
        CreateGuardRequest request = parser.parse(body, CreateGuardRequest.class);
        return onboarding.create(complexId, request, jwt.getTokenValue());
    }
}

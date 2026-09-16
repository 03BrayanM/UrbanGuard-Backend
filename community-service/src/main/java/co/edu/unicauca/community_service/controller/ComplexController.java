package co.edu.unicauca.community_service.controller;

import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import co.edu.unicauca.community_service.service.ComplexOnboardingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/complexes")
public class ComplexController {

    private final StrictRequestParser parser;
    private final ComplexOnboardingService onboarding;

    public ComplexController(StrictRequestParser parser, ComplexOnboardingService onboarding) {
        this.parser = parser;
        this.onboarding = onboarding;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateComplexResponse create(@RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        CreateComplexRequest request = parser.parse(body, CreateComplexRequest.class);
        return onboarding.create(request, jwt.getTokenValue());
    }
}

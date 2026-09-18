package co.edu.unicauca.community_service.controller;

import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.ComplexSummaryResponse;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import co.edu.unicauca.community_service.service.ComplexListingService;
import co.edu.unicauca.community_service.service.ComplexOnboardingService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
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
    private final ComplexListingService listing;

    public ComplexController(StrictRequestParser parser, ComplexOnboardingService onboarding,
            ComplexListingService listing) {
        this.parser = parser;
        this.onboarding = onboarding;
        this.listing = listing;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateComplexResponse create(@RequestBody String body, @AuthenticationPrincipal Jwt jwt) {
        CreateComplexRequest request = parser.parse(body, CreateComplexRequest.class);
        return onboarding.create(request, jwt.getTokenValue());
    }

    @GetMapping
    public List<ComplexSummaryResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return listing.list(jwt.getTokenValue());
    }
}

package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.service.activation.ActivationCodeVerifier;
import co.edu.unicauca.community_service.dto.request.CreateComplexRequest;
import co.edu.unicauca.community_service.dto.response.CreateComplexResponse;
import co.edu.unicauca.community_service.client.IdentityClient;
import org.springframework.stereotype.Service;

@Service
public class ComplexOnboardingService {

    private final ActivationCodeVerifier verifier;
    private final IdentityClient identityClient;
    private final ComplexCreationTransaction creation;

    public ComplexOnboardingService(ActivationCodeVerifier verifier, IdentityClient identityClient,
            ComplexCreationTransaction creation) {
        this.verifier = verifier;
        this.identityClient = identityClient;
        this.creation = creation;
    }

    public CreateComplexResponse create(CreateComplexRequest request, String originalJwt) {
        verifier.verify(request.activationCode());
        UUID userId = identityClient.currentUserId(originalJwt);
        return creation.create(userId, request);
    }
}

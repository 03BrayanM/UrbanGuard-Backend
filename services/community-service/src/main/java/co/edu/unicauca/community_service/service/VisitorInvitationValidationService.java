package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction.ValidationResult;
import org.springframework.stereotype.Service;

@Service
public class VisitorInvitationValidationService {

    private final IdentityClient identity;
    private final VisitorInvitationValidationTransaction transaction;

    public VisitorInvitationValidationService(IdentityClient identity,
            VisitorInvitationValidationTransaction transaction) {
        this.identity = identity;
        this.transaction = transaction;
    }

    public VisitorInvitationValidationResponse validate(UUID complexId, String body, String originalJwt) {
        UUID guardUserId = identity.currentUserId(originalJwt);
        // El arribo se encola en el outbox dentro de la misma transacción.
        ValidationResult result = transaction.validate(complexId, guardUserId, body);
        return result.response();
    }
}

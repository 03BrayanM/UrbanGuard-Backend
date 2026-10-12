package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.messaging.VisitorArrivalPublisher;
import co.edu.unicauca.community_service.service.VisitorInvitationValidationTransaction.ValidationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class VisitorInvitationValidationService {
    private static final Logger log = LoggerFactory.getLogger(VisitorInvitationValidationService.class);

    private final IdentityClient identity;
    private final VisitorInvitationValidationTransaction transaction;
    private final VisitorArrivalPublisher arrivals;

    public VisitorInvitationValidationService(IdentityClient identity,
            VisitorInvitationValidationTransaction transaction, VisitorArrivalPublisher arrivals) {
        this.identity = identity;
        this.transaction = transaction;
        this.arrivals = arrivals;
    }

    public VisitorInvitationValidationResponse validate(UUID complexId, String body, String originalJwt) {
        UUID guardUserId = identity.currentUserId(originalJwt);
        // La transacción ya hizo commit al retornar: publicar aquí es post-commit.
        ValidationResult result = transaction.validate(complexId, guardUserId, body);
        notifyArrival(complexId, result);
        return result.response();
    }

    private void notifyArrival(UUID complexId, ValidationResult result) {
        try {
            VisitorInvitationValidationResponse response = result.response();
            arrivals.publishArrival(complexId, response.invitationId(), result.creatorUserId(),
                    response.visitorName(), response.guestCount());
        } catch (Exception ex) {
            // Best-effort: el visitante ya fue admitido; la notificación es informativa.
            log.warn("No se pudo publicar el arribo del visitante invitationId={}", result.response().invitationId(), ex);
        }
    }
}

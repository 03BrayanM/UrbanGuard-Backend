package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateVisitorInvitationRequest;
import co.edu.unicauca.community_service.dto.response.CreateVisitorInvitationResponse;
import co.edu.unicauca.community_service.entity.VisitorInvitation;
import co.edu.unicauca.community_service.exception.ApiException;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class VisitorInvitationService {
    private static final int MAX_ATTEMPTS = 3;
    private static final Set<String> RETRYABLE_CONSTRAINTS = Set.of(
            "uq_visitor_invitations_token_hash",
            "uq_visitor_invitations_key_iv");

    private final IdentityClient identity;
    private final VisitorInvitationTokenGenerator generator;
    private final VisitorInvitationTokenHasher hasher;
    private final VisitorInvitationTokenCipher cipher;
    private final VisitorInvitationTransaction transaction;
    private final Clock clock;

    public VisitorInvitationService(IdentityClient identity, VisitorInvitationTokenGenerator generator,
            VisitorInvitationTokenHasher hasher, VisitorInvitationTokenCipher cipher,
            VisitorInvitationTransaction transaction, Clock visitorInvitationClock) {
        this.identity = identity;
        this.generator = generator;
        this.hasher = hasher;
        this.cipher = cipher;
        this.transaction = transaction;
        this.clock = visitorInvitationClock;
    }

    public CreateVisitorInvitationResponse create(UUID complexId, CreateVisitorInvitationRequest request,
            String originalJwt) {
        if (request.visitDate().isBefore(LocalDate.now(clock))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "visitDate no puede estar en el pasado");
        }
        UUID creatorUserId = identity.currentUserId(originalJwt);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            UUID invitationId = UUID.randomUUID();
            String token = generator.generate();
            String tokenHash = hasher.hash(token);
            VisitorInvitationTokenCipher.EncryptedToken encrypted = cipher.encrypt(invitationId, token);
            Instant createdAt = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
            try {
                VisitorInvitation saved = transaction.create(invitationId, creatorUserId, complexId,
                        request.visitorName().trim(), request.guestCount(), request.visitDate(), tokenHash,
                        encrypted.ciphertext(), encrypted.iv(), encrypted.keyVersion(), createdAt);
                return new CreateVisitorInvitationResponse(saved.getId(), token, saved.getVisitDate());
            } catch (DataIntegrityViolationException ex) {
                if (!isRetryableCollision(ex)) {
                    throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                            "No fue posible crear la invitación de visitante");
                }
            }
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                "No fue posible generar el token de visitante");
    }

    private boolean isRetryableCollision(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof PSQLException postgres && postgres.getServerErrorMessage() != null
                    && "23505".equals(postgres.getSQLState())
                    && RETRYABLE_CONSTRAINTS.contains(postgres.getServerErrorMessage().getConstraint())) {
                return true;
            }
        }
        return false;
    }
}

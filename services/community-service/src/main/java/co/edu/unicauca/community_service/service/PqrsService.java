package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class PqrsService {
    private final IdentityClient identity;
    private final PqrsFingerprint fingerprint;
    private final PqrsTransaction transaction;
    private final Clock clock;

    public PqrsService(IdentityClient identity, PqrsFingerprint fingerprint,
            PqrsTransaction transaction, @Qualifier("pqrsClock") Clock clock) {
        this.identity = identity;
        this.fingerprint = fingerprint;
        this.transaction = transaction;
        this.clock = clock;
    }

    public CreatePqrsResponse create(UUID complexId, String key, CreatePqrsRequest body, String bearer) {
        if (key == null || !key.matches("[!-~]{1,128}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key inválida");
        }
        UUID authorId = identity.currentUserId(bearer);
        String hash = fingerprint.hash(body);
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        PqrsTransaction.CreationResult result;
        try {
            result = transaction.create(complexId, authorId, key, hash, body, now);
        } catch (DataIntegrityViolationException ex) {
            if (!isConcurrentKeyCollision(ex)) {
                throw ex;
            }
            // A failed JPA flush invalidates its transaction. Read only after rollback.
            result = transaction.replayAfterConcurrentInsert(complexId, authorId, key, hash);
        }
        return result.response();
    }

    private boolean isConcurrentKeyCollision(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof PSQLException postgres && postgres.getServerErrorMessage() != null
                    && "23505".equals(postgres.getSQLState())
                    && "uq_pqrs_idempotency_scope".equals(postgres.getServerErrorMessage().getConstraint())) {
                return true;
            }
        }
        return false;
    }
}

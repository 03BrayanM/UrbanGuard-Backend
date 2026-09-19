package co.edu.unicauca.community_service.service;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.JoinCodeResponse;
import co.edu.unicauca.community_service.exception.ApiException;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class JoinCodeService {
    private static final int MAX_ATTEMPTS = 8;
    private final IdentityClient identity;
    private final JoinCodeGenerator generator;
    private final JoinCodeHasher hasher;
    private final JoinCodeRotationTransaction rotation;

    public JoinCodeService(IdentityClient identity, JoinCodeGenerator generator,
            JoinCodeHasher hasher, JoinCodeRotationTransaction rotation) {
        this.identity = identity;
        this.generator = generator;
        this.hasher = hasher;
        this.rotation = rotation;
    }

    public JoinCodeResponse generate(UUID complexId, String originalJwt) {
        UUID userId = identity.currentUserId(originalJwt);
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String code = generator.generate();
            String hash = hasher.hash(code);
            try {
                return new JoinCodeResponse(code, rotation.rotate(userId, complexId, hash));
            } catch (JoinCodeCollisionException ex) {
                // Another code already owns this HMAC; generate a different value.
            } catch (DataIntegrityViolationException ex) {
                if (!isHashCollision(ex)) {
                    throw ex;
                }
                // The failed transaction has ended; the next call opens a new one.
            }
        }
        throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No fue posible generar el código de vinculación");
    }

    private boolean isHashCollision(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof PSQLException postgres && postgres.getServerErrorMessage() != null
                    && "23505".equals(postgres.getSQLState())
                    && "uq_join_codes_code_hash".equals(postgres.getServerErrorMessage().getConstraint())) {
                return true;
            }
        }
        return false;
    }
}

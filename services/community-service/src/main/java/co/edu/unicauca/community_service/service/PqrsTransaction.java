package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsIdempotency;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.messaging.PqrsCreatedPublisher;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.PqrsIdempotencyRepository;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PqrsTransaction {
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final PqrsRepository pqrs;
    private final PqrsIdempotencyRepository requests;
    private final PqrsCreatedPublisher publisher;

    public PqrsTransaction(ResidentialComplexRepository complexes, MembershipRepository memberships,
            PqrsRepository pqrs, PqrsIdempotencyRepository requests, PqrsCreatedPublisher publisher) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.pqrs = pqrs;
        this.requests = requests;
        this.publisher = publisher;
    }

    @Transactional
    public CreationResult create(UUID complexId, UUID authorId, String key, String fingerprint,
            CreatePqrsRequest body, Instant now) {
        ResidentialComplex complex = authorizedComplex(complexId, authorId);
        requests.deleteExpired(now);
        var existing = requests.findByComplexIdAndAuthorIdAndIdempotencyKey(complexId, authorId, key);
        if (existing.isPresent()) {
            return replay(existing.get(), fingerprint);
        }

        Pqrs created = pqrs.saveAndFlush(new Pqrs(UUID.randomUUID(), complex, authorId,
                body.type(), body.subject(), body.description(), now));
        requests.saveAndFlush(new PqrsIdempotency(complexId, authorId, key,
                fingerprint, created.getId(), now));
        publisher.publish(complex.getId(), created.getId(), now);
        return new CreationResult(CreatePqrsResponse.from(created), true);
    }

    @Transactional(readOnly = true)
    public CreationResult replayAfterConcurrentInsert(UUID complexId, UUID authorId,
            String key, String fingerprint) {
        authorizedComplex(complexId, authorId);
        PqrsIdempotency existing = requests.findByComplexIdAndAuthorIdAndIdempotencyKey(
                complexId, authorId, key).orElseThrow(() -> new IllegalStateException("Resultado idempotente no disponible"));
        return replay(existing, fingerprint);
    }

    private ResidentialComplex authorizedComplex(UUID complexId, UUID authorId) {
        ResidentialComplex complex = complexes.findById(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        if (!memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                authorId, complexId, MembershipRole.RESIDENT)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        return complex;
    }

    private CreationResult replay(PqrsIdempotency existing, String fingerprint) {
        if (!existing.getFingerprint().equals(fingerprint)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT");
        }
        Pqrs stored = pqrs.findById(existing.getPqrsId())
                .orElseThrow(() -> new IllegalStateException("PQRS idempotente no disponible"));
        return new CreationResult(CreatePqrsResponse.from(stored), false);
    }

    public record CreationResult(CreatePqrsResponse response, boolean created) {
    }
}

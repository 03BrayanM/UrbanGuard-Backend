package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinCodeStatus;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JoinCodeRotationTransaction {
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final JoinCodeRepository codes;

    public JoinCodeRotationTransaction(ResidentialComplexRepository complexes,
            MembershipRepository memberships, JoinCodeRepository codes) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.codes = codes;
    }

    @Transactional
    public Instant rotate(UUID userId, UUID complexId, String codeHash) {
        ResidentialComplex complex = complexes.findByIdForUpdate(complexId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        boolean admin = memberships.findByUserIdAndComplex_IdAndActiveTrue(userId, complexId)
                .map(membership -> membership.getRole() == MembershipRole.ADMIN)
                .orElse(false);
        if (!admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        if (codes.existsByCodeHash(codeHash)) {
            throw new JoinCodeCollisionException();
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        codes.findByComplex_IdAndStatus(complexId, JoinCodeStatus.ACTIVE).ifPresent(previous -> {
            previous.revoke(now);
            codes.saveAndFlush(previous);
        });
        JoinCode next = codes.saveAndFlush(new JoinCode(complex, codeHash, now));
        return next.getExpiresAt();
    }
}

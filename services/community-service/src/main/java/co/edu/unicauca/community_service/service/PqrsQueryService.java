package co.edu.unicauca.community_service.service;

import java.util.List;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.CreatePqrsResponse;
import co.edu.unicauca.community_service.dto.response.PqrsSummaryResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.Pqrs;
import co.edu.unicauca.community_service.entity.PqrsStatus;
import co.edu.unicauca.community_service.entity.PqrsType;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.PqrsRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PqrsQueryService {
    private final IdentityClient identity;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final PqrsRepository pqrs;

    public PqrsQueryService(IdentityClient identity, ResidentialComplexRepository complexes,
            MembershipRepository memberships, PqrsRepository pqrs) {
        this.identity = identity;
        this.complexes = complexes;
        this.memberships = memberships;
        this.pqrs = pqrs;
    }

    @Transactional(readOnly = true)
    public List<PqrsSummaryResponse> list(UUID complexId, String statusParam, String typeParam, String bearer) {
        UUID authorId = authorizedAuthor(complexId, bearer);
        PqrsStatus status = parseFilter(PqrsStatus.class, statusParam);
        PqrsType type = parseFilter(PqrsType.class, typeParam);
        List<Pqrs> matches;
        if (status != null && type != null) {
            matches = pqrs.findByComplex_IdAndAuthorIdAndStatusAndTypeOrderByCreatedAtDescIdDesc(
                    complexId, authorId, status, type);
        } else if (status != null) {
            matches = pqrs.findByComplex_IdAndAuthorIdAndStatusOrderByCreatedAtDescIdDesc(
                    complexId, authorId, status);
        } else if (type != null) {
            matches = pqrs.findByComplex_IdAndAuthorIdAndTypeOrderByCreatedAtDescIdDesc(
                    complexId, authorId, type);
        } else {
            matches = pqrs.findByComplex_IdAndAuthorIdOrderByCreatedAtDescIdDesc(complexId, authorId);
        }
        return matches.stream().map(PqrsSummaryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public CreatePqrsResponse detail(UUID complexId, UUID pqrsId, String bearer) {
        UUID authorId = authorizedAuthor(complexId, bearer);
        return pqrs.findByIdAndComplex_IdAndAuthorId(pqrsId, complexId, authorId)
                .map(CreatePqrsResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PQRS no encontrada"));
    }

    private UUID authorizedAuthor(UUID complexId, String bearer) {
        UUID authorId = identity.currentUserId(bearer);
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        if (!memberships.existsByUserIdAndComplex_IdAndRole(authorId, complexId, MembershipRole.RESIDENT)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        return authorId;
    }

    private static <T extends Enum<T>> T parseFilter(Class<T> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Filtro de PQRS inválido");
        }
    }
}

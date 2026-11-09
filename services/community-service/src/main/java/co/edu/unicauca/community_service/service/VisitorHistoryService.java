package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.response.VisitorHistoryItemResponse;
import co.edu.unicauca.community_service.dto.response.VisitorHistoryPageResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.HistoryProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VisitorHistoryService {
    private final IdentityClient identity;
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final VisitorInvitationRepository invitations;
    private final Clock clock;

    public VisitorHistoryService(IdentityClient identity, ResidentialComplexRepository complexes,
            MembershipRepository memberships, VisitorInvitationRepository invitations,
            Clock visitorInvitationClock) {
        this.identity = identity;
        this.complexes = complexes;
        this.memberships = memberships;
        this.invitations = invitations;
        this.clock = visitorInvitationClock;
    }

    @Transactional(readOnly = true)
    public VisitorHistoryPageResponse list(UUID complexId, String originalJwt, String actorRole,
            LocalDate from, LocalDate to, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Paginación inválida");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Rango de fechas inválido");
        }
        UUID actorId = identity.currentUserId(originalJwt);
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        if (!"ADMIN".equals(actorRole)
                || !memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                        actorId, complexId, MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }
        Instant fromStart = startOfDay(from);
        Instant toExclusive;
        try {
            toExclusive = to == null ? null : startOfDay(to.plusDays(1));
        } catch (DateTimeException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Rango de fechas inválido");
        }
        Page<HistoryProjection> found = invitations.findHistory(complexId, fromStart, toExclusive,
                PageRequest.of(page, size));
        Map<UUID, String> creatorNames = new LinkedHashMap<>();
        for (HistoryProjection item : found.getContent()) {
            creatorNames.computeIfAbsent(item.getCreatorUserId(), this::creatorName);
        }
        return new VisitorHistoryPageResponse(found.getContent().stream()
                .map(item -> new VisitorHistoryItemResponse(item.getId(),
                        creatorNames.get(item.getCreatorUserId()), item.getVisitorName(),
                        item.getGuestCount(), item.getUsedAt()))
                .toList(), found.getNumber(), found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    private Instant startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay(clock.getZone()).toInstant();
    }

    private String creatorName(UUID id) {
        return identity.findUser(id).map(user -> {
            String name = Stream.of(user.nombres(), user.apellidos())
                    .filter(part -> part != null && !part.isBlank())
                    .map(String::trim)
                    .reduce((left, right) -> left + " " + right).orElse("");
            return name.isBlank() ? "Usuario" : name;
        }).orElse("Usuario");
    }
}

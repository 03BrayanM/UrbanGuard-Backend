package co.edu.unicauca.community_service.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.ValidateVisitorInvitationRequest;
import co.edu.unicauca.community_service.dto.response.VisitorInvitationValidationResponse;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.VisitorInvitationStatus;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.exception.VisitorInvitationValidationException;
import co.edu.unicauca.community_service.messaging.VisitorArrivalPublisher;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository;
import co.edu.unicauca.community_service.repository.VisitorInvitationRepository.ValidationProjection;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class VisitorInvitationValidationTransaction {
    private final ResidentialComplexRepository complexes;
    private final MembershipRepository memberships;
    private final VisitorInvitationRepository invitations;
    private final VisitorInvitationTokenHasher hasher;
    private final StrictRequestParser parser;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final VisitorArrivalPublisher arrivals;

    public VisitorInvitationValidationTransaction(ResidentialComplexRepository complexes,
            MembershipRepository memberships, VisitorInvitationRepository invitations,
            VisitorInvitationTokenHasher hasher, StrictRequestParser parser, ObjectMapper objectMapper,
            Clock visitorInvitationClock, VisitorArrivalPublisher arrivals) {
        this.complexes = complexes;
        this.memberships = memberships;
        this.invitations = invitations;
        this.hasher = hasher;
        this.parser = parser;
        this.objectMapper = objectMapper;
        this.clock = visitorInvitationClock;
        this.arrivals = arrivals;
    }

    @Transactional
    public ValidationResult validate(UUID complexId, UUID guardUserId, String body) {
        if (!complexes.existsById(complexId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado");
        }
        if (!memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                guardUserId, complexId, MembershipRole.GUARD)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Acceso denegado");
        }

        String code = parseCode(body);
        String tokenHash = hasher.hash(code);
        ValidationProjection invitation = invitations.findValidationByHashAndComplex(tokenHash, complexId)
                .orElseThrow(VisitorInvitationValidationTransaction::invalidToken);
        Instant usedAt = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDate today = LocalDate.ofInstant(usedAt, clock.getZone());
        rejectUnavailable(invitation, today);

        int updated = invitations.consumeIfActiveToday(tokenHash, complexId, today, usedAt);
        if (updated == 0) {
            ValidationProjection fresh = invitations.findValidationByHashAndComplex(tokenHash, complexId)
                    .orElseThrow(VisitorInvitationValidationTransaction::invalidToken);
            rejectUnavailable(fresh, today);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No fue posible validar la invitación");
        }
        if (updated != 1) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No fue posible validar la invitación");
        }
        arrivals.publishArrival(complexId, invitation.getId(), invitation.getCreatorUserId(),
                invitation.getVisitorName(), invitation.getGuestCount());
        return new ValidationResult(
                new VisitorInvitationValidationResponse(invitation.getId(), invitation.getVisitorName(),
                        invitation.getGuestCount(), invitation.getVisitDate(), VisitorInvitationStatus.USED, usedAt),
                invitation.getCreatorUserId());
    }

    private String parseCode(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject() || !root.path("code").isString()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Tipos de datos inválidos");
            }
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cuerpo de la petición inválido");
        }
        String code = parser.parse(body, ValidateVisitorInvitationRequest.class).code();
        if (code.length() != 22 || !code.matches("[A-Za-z0-9_-]{22}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Formato de code inválido");
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(code);
            if (decoded.length != 16 || !Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(code)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Formato de code inválido");
            }
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Formato de code inválido");
        }
        return code;
    }

    private static void rejectUnavailable(ValidationProjection invitation, LocalDate today) {
        if (invitation.getStatus() == VisitorInvitationStatus.USED) {
            throw new VisitorInvitationValidationException(HttpStatus.CONFLICT, "USED",
                    "El código de la invitación ya fue utilizado.");
        }
        if (invitation.getVisitDate().isBefore(today)) {
            throw new VisitorInvitationValidationException(HttpStatus.GONE, "EXPIRED",
                    "El código de la invitación expiró.");
        }
        if (invitation.getVisitDate().isAfter(today)) {
            throw new VisitorInvitationValidationException(HttpStatus.CONFLICT, "NOT_YET_VALID",
                    "El código de la invitación todavía no es válido.");
        }
    }

    private static VisitorInvitationValidationException invalidToken() {
        return new VisitorInvitationValidationException(HttpStatus.NOT_FOUND, "INVALID_TOKEN",
                "Código de invitación no encontrado.");
    }

    /**
     * Respuesta hacia el guardia más el creador de la invitación (uso interno:
     * el creador es la audiencia del evento de arribo y no sale en la API).
     */
    public record ValidationResult(VisitorInvitationValidationResponse response, UUID creatorUserId) {
    }
}

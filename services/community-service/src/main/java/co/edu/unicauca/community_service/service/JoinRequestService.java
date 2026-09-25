package co.edu.unicauca.community_service.service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.CreateJoinRequest;
import co.edu.unicauca.community_service.dto.response.ComplexLookupResponse;
import co.edu.unicauca.community_service.dto.response.CommunityMeResponse;
import co.edu.unicauca.community_service.dto.response.ComplexSummaryResponse;
import co.edu.unicauca.community_service.dto.response.JoinRequestResponse;
import co.edu.unicauca.community_service.entity.JoinCode;
import co.edu.unicauca.community_service.entity.JoinCodeStatus;
import co.edu.unicauca.community_service.entity.JoinRequest;
import co.edu.unicauca.community_service.entity.JoinRequestStatus;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.JoinCodeRepository;
import co.edu.unicauca.community_service.repository.JoinRequestRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class JoinRequestService {
    private static final Logger log = LoggerFactory.getLogger(JoinRequestService.class);
    private final JoinCodeRepository joinCodes;
    private final JoinCodeHasher hasher;
    private final ResidentialComplexRepository complexes;
    private final UnitRepository units;
    private final JoinRequestRepository requests;
    private final MembershipRepository memberships;
    private final IdentityClient identity;
    private final JoinRequestTransaction transaction;

    public JoinRequestService(JoinCodeRepository joinCodes, JoinCodeHasher hasher,
            ResidentialComplexRepository complexes, UnitRepository units,
            JoinRequestRepository requests, MembershipRepository memberships,
            IdentityClient identity, JoinRequestTransaction transaction) {
        this.joinCodes = joinCodes;
        this.hasher = hasher;
        this.complexes = complexes;
        this.units = units;
        this.requests = requests;
        this.memberships = memberships;
        this.identity = identity;
        this.transaction = transaction;
    }

    @Transactional(readOnly = true)
    public ComplexLookupResponse lookup(String code) {
        String normalizedCode = code.trim().toUpperCase(Locale.ROOT);
        String hash = hasher.hash(normalizedCode);
        log.info("Join-code lookup received: length={}", normalizedCode.length());
        return joinCodes.findAll().stream()
                .filter(j -> j.getStatus() == JoinCodeStatus.ACTIVE && j.isValidAt(Instant.now())
                        && j.getCodeHash().trim().equals(hash))
                .findFirst()
                .map(JoinCode::getComplex)
                .map(c -> new ComplexLookupResponse(c.getId(), c.getName(), c.getAddress(), c.getCity(),
                        c.getNumberOfUnits(), units.findAllByComplex_IdOrderByIdentifier(c.getId()).stream()
                                .map(u -> new co.edu.unicauca.community_service.dto.response.UnitLookupResponse(
                                        u.getId(), u.getIdentifier()))
                                .toList()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Código de conjunto inválido"));
    }

    @Transactional
    public JoinRequest create(CreateJoinRequest input, Jwt jwt) {
        String token = jwt.getTokenValue();
        UUID userId = identity.currentUserId(token);
        ResidentialComplex complex = complexes.findById(input.complexId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Conjunto no encontrado"));
        Unit unit = units.findByIdAndComplex_Id(input.unitId(), complex.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unidad no pertenece al conjunto"));
        if (memberships.findByUserIdAndComplex_Id(userId, complex.getId()).isPresent()
                || requests.existsByUserIdAndComplex_IdAndStatus(userId, complex.getId(), JoinRequestStatus.PENDING)) {
            throw new ApiException(HttpStatus.CONFLICT, "El usuario ya tiene una vinculación o solicitud pendiente");
        }
        // Snapshot del solicitante desde los claims del JWT validado (el front
        // garantiza el nombre en Auth0; el claim rota al `https://urbanguard.com/name`).
        String applicantName = jwt.getClaimAsString("https://urbanguard.com/name");
        if (applicantName == null || applicantName.isBlank()) {
            applicantName = jwt.getClaimAsString("name");
        }
        String applicantEmail = jwt.getClaimAsString("email");
        log.info("[JOIN-REQUESTS] Llega solicitud: userId={} complexId={} unitId={} nombre={} email={}",
                userId, complex.getId(), unit.getId(), applicantName, applicantEmail);
        try {
            return requests.saveAndFlush(new JoinRequest(userId, complex, unit, applicantName, applicantEmail));
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "La solicitud ya existe");
        }
    }

    @Transactional(readOnly = true)
    public List<JoinRequestResponse> listForAdmin(String status, String jwt) {
        UUID adminId = identity.currentUserId(jwt);
        JoinRequestStatus requestStatus;
        try {
            requestStatus = JoinRequestStatus.valueOf(status.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Estado no soportado");
        }
        List<JoinRequestResponse> result = requests.findForAdmin(requestStatus, adminId).stream()
                .map(this::toResponse).toList();
        log.info("[JOIN-REQUESTS] Admin {} consultó estado={}: {} solicitud(es) recibidas",
                adminId, requestStatus, result.size());
        return result;
    }

    @Transactional
    public JoinRequest approve(UUID requestId, String jwt, String auth0Subject) {
        UUID adminId = identity.currentUserId(jwt);
        log.info("[APPROVE] Iniciando aprobación de solicitud ID={} por adminId={}", requestId, adminId);
        JoinRequest pending = requests.findById(requestId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Solicitud no encontrada"));
        if (!memberships.existsByUserIdAndComplex_IdAndRole(adminId, pending.getComplex().getId(),
                MembershipRole.ADMIN)) {
            log.warn("[APPROVE] Admin ID={} no tiene alcance sobre el conjunto ID={}", adminId,
                    pending.getComplex().getId());
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
        boolean alreadyResident = memberships.existsByUserIdAndRole(pending.getUserId(), MembershipRole.RESIDENT)
                || memberships.existsByUserIdAndRole(pending.getUserId(), MembershipRole.ADMIN);
        JoinRequest request = transaction.approve(requestId, adminId);
        log.info("[APPROVE] Aprobación local en DB exitosa para solicitud ID={}", requestId);

        IdentityClient.UserDetails applicant = null;
        try {
            applicant = identity.getUser(pending.getUserId());
            log.info("[APPROVE] Solicitante encontrado en identity: publicId={}, auth0Subject={}", pending.getUserId(),
                    applicant.userId());
            String organizationId = pending.getComplex().getAuth0OrganizationId();
            if (organizationId == null || organizationId.isBlank()) {
                throw new IllegalStateException("El conjunto no tiene una organización de Auth0 configurada");
            }
            log.info("[APPROVE] Agregando usuario auth0Subject={} a Auth0 org={}", applicant.userId(), organizationId);
            identity.addOrganizationMember(organizationId, applicant.userId());
            request.markOrganizationSynchronized();
            request.markRoleSynchronized();
            log.info("[APPROVE] Usuario auth0Subject={} agregado y rol de organización asignado en org={}",
                    applicant.userId(), organizationId);
        } catch (RuntimeException ex) {
            log.error("[APPROVE] Error al sincronizar usuario con organización Auth0 para solicitud ID={}: {}",
                    requestId, ex.getMessage(), ex);
            request.markOrganizationSyncFailure(ex.getMessage());
            request.markRoleSyncFailure(ex.getMessage());
        }
        return requests.save(request);
    }

    public JoinRequest reject(UUID requestId, String jwt, String reason) {
        UUID adminId = identity.currentUserId(jwt);
        JoinRequest pending = requests.findById(requestId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Solicitud no encontrada"));
        if (!memberships.existsByUserIdAndComplex_IdAndRole(adminId, pending.getComplex().getId(),
                MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
        return transaction.reject(requestId, adminId, reason);
    }

    @Transactional
    public CommunityMeResponse me(String jwt, String auth0Subject) {
        UUID userId = identity.currentUserId(jwt);
        List<JoinRequest> ownRequests = requests.findForUser(userId);
        boolean pendingSync = ownRequests.stream().anyMatch(r -> r.getStatus() == JoinRequestStatus.APPROVED
                && r.isRoleSyncPending());
        if (pendingSync) {
            ownRequests.stream().filter(r -> r.getStatus() == JoinRequestStatus.APPROVED && r.isRoleSyncPending())
                    .findFirst().ifPresent(request -> {
                        try {
                            identity.promoteRole(auth0Subject, "RESIDENT");
                            request.markRoleSynchronized();
                            requests.save(request);
                        } catch (RuntimeException ex) {
                            request.markRoleSyncFailure(ex.getMessage());
                            requests.save(request);
                        }
                    });
        }
        ownRequests.stream().filter(r -> r.getStatus() == JoinRequestStatus.APPROVED
                && r.isOrganizationSyncPending()).findFirst().ifPresent(request -> {
                    try {
                        IdentityClient.UserDetails user = identity.getUser(request.getUserId());
                        String organizationId = request.getComplex().getAuth0OrganizationId();
                        if (organizationId == null || organizationId.isBlank()) {
                            throw new IllegalStateException(
                                    "El conjunto no tiene una organización de Auth0 configurada");
                        }
                        identity.addOrganizationMember(organizationId, user.userId());
                        request.markOrganizationSynchronized();
                        requests.save(request);
                    } catch (RuntimeException ex) {
                        request.markOrganizationSyncFailure(ex.getMessage());
                        requests.save(request);
                    }
                });
        List<Membership> membershipsForUser = memberships.findAllWithComplexByUserId(userId);
        ownRequests = requests.findForUser(userId);
        boolean refresh = ownRequests.stream().anyMatch(r -> r.getStatus() == JoinRequestStatus.APPROVED
                && !r.isRoleSyncPending());
        return new CommunityMeResponse(
                membershipsForUser.stream().map(this::toSummary).toList(),
                ownRequests.stream().filter(r -> r.getStatus() == JoinRequestStatus.PENDING)
                        .map(this::toResponse).toList(),
                refresh);
    }

    private ComplexSummaryResponse toSummary(Membership membership) {
        ResidentialComplex c = membership.getComplex();
        return new ComplexSummaryResponse(c.getId(), c.getName(), c.getAddress(), c.getCity(),
                c.getNumberOfUnits(), membership.getRole(),
                membership.getUnitReference() == null ? membership.getUnit()
                        : membership.getUnitReference().getIdentifier());
    }

    public JoinRequestResponse toResponse(JoinRequest request) {
        // 1. Snapshot capturado al crear la solicitud (siempre disponible para las nuevas).
        String applicantName = request.getApplicantName();
        String applicantEmail = request.getApplicantEmail();
        // 2. Fallback: enriquecer desde identity (cubre solicitudes previas al snapshot).
        if (applicantName == null || applicantName.isBlank() || applicantEmail == null || applicantEmail.isBlank()) {
            try {
                IdentityClient.UserDetails user = identity.getUser(request.getUserId());
                String fullName = String.join(" ",
                        user.nombres() == null ? "" : user.nombres().trim(),
                        user.apellidos() == null ? "" : user.apellidos().trim()).trim();
                if ((applicantName == null || applicantName.isBlank()) && !fullName.isBlank()) {
                    applicantName = fullName;
                }
                if ((applicantEmail == null || applicantEmail.isBlank())
                        && user.email() != null && !user.email().isBlank()) {
                    applicantEmail = user.email();
                }
            } catch (RuntimeException ex) {
                log.warn("No se pudo enriquecer la solicitud {} con datos del usuario {}", request.getId(),
                        request.getUserId());
            }
        }
        // 3. Último recurso: nunca mostrar el userId (UUID) como nombre.
        if (applicantName == null || applicantName.isBlank()) {
            applicantName = "Usuario";
        }
        return JoinRequestResponse.from(request, applicantName, applicantEmail == null ? "" : applicantEmail);
    }
}

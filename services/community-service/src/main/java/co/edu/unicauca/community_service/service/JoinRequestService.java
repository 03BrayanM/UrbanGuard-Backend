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
import co.edu.unicauca.community_service.messaging.JoinRequestCreatedPublisher;
import co.edu.unicauca.community_service.messaging.JoinRequestDecisionPublisher;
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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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
    private final JoinRequestDecisionPublisher decisions;
    private final JoinRequestCreatedPublisher createdPublisher;

    public JoinRequestService(JoinCodeRepository joinCodes, JoinCodeHasher hasher,
            ResidentialComplexRepository complexes, UnitRepository units,
            JoinRequestRepository requests, MembershipRepository memberships,
            IdentityClient identity, JoinRequestTransaction transaction,
            JoinRequestDecisionPublisher decisions,
            JoinRequestCreatedPublisher createdPublisher) {
        this.joinCodes = joinCodes;
        this.hasher = hasher;
        this.complexes = complexes;
        this.units = units;
        this.requests = requests;
        this.memberships = memberships;
        this.identity = identity;
        this.transaction = transaction;
        this.decisions = decisions;
        this.createdPublisher = createdPublisher;
    }

    @Transactional(readOnly = true)
    public ComplexLookupResponse lookup(String code) {
        String normalizedCode = code.trim().toUpperCase(Locale.ROOT);
        String hash = hashJoinCode(normalizedCode);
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
        String suppliedCode = input.codigo() == null ? "" : input.codigo().trim();
        if (suppliedCode.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Código de vinculación inválido");
        }
        JoinCode joinCode = requireActiveJoinCode(complex.getId(), suppliedCode);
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
            JoinRequest saved = requests.saveAndFlush(
                    new JoinRequest(userId, complex, unit, joinCode, applicantName, applicantEmail));
            notifyCreatedBestEffort(complex.getId(), saved, unit.getIdentifier());
            return saved;
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "La solicitud ya existe");
        }
    }

    private void notifyCreatedBestEffort(UUID complexId, JoinRequest saved, String unitLabel) {
        if (saved == null || saved.getId() == null) {
            return;
        }
        try {
            Instant occurredAt = saved.getCreatedAt() != null ? saved.getCreatedAt() : Instant.now();
            createdPublisher.publish(complexId, saved.getId(), unitLabel, occurredAt);
        } catch (RuntimeException ex) {
            log.warn("No se pudo encolar notificación de nueva solicitud requestId={}", saved.getId(), ex);
        }
    }

    private String hashJoinCode(String code) {
        try {
            return hasher.hash(code.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            // El formato inválido es un error de la petición, no del servidor.
            throw new ApiException(HttpStatus.BAD_REQUEST, "Formato de código inválido");
        }
    }

    private JoinCode requireActiveJoinCode(UUID complexId, String suppliedCode) {
        String hash = hashJoinCode(suppliedCode);
        return joinCodes.findByComplex_IdAndStatus(complexId, JoinCodeStatus.ACTIVE)
                .filter(joinCode -> joinCode.isValidAt(Instant.now()))
                .filter(joinCode -> joinCode.getCodeHash().trim().equals(hash))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Código de vinculación inválido"));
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
        if (!memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(adminId, pending.getComplex().getId(),
                MembershipRole.ADMIN)) {
            log.warn("[APPROVE] Admin ID={} no tiene alcance sobre el conjunto ID={}", adminId,
                    pending.getComplex().getId());
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
        JoinRequest request = transaction.approve(requestId, adminId);
        log.info("[APPROVE] Aprobación local en DB exitosa para solicitud ID={}", requestId);

        String organizationId = pending.getComplex().getAuth0OrganizationId();
        if (organizationId == null || organizationId.isBlank()) {
            String message = "El conjunto no tiene una organización de Auth0 configurada";
            log.warn("[APPROVE] {} para solicitud ID={}", message, requestId);
            request.markOrganizationSyncFailure(message);
            request.markRoleSyncFailure(message);
            return requests.save(request);
        }

        try {
            IdentityClient.UserDetails applicant = identity.getUser(pending.getUserId());
            log.info("[APPROVE] Solicitante encontrado en identity: publicId={}, auth0Subject={}", pending.getUserId(),
                    applicant.userId());
            log.info("[APPROVE] Agregando usuario auth0Subject={} a Auth0 org={}", applicant.userId(), organizationId);
            identity.addOrganizationMember(organizationId, applicant.userId());
            request.markOrganizationSynchronized();
            request.markRoleSynchronized();
            log.info("[APPROVE] Usuario auth0Subject={} agregado y rol de organización asignado en org={}",
                    applicant.userId(), organizationId);
        } catch (ApiException ex) {
            log.warn("[APPROVE] Sincronización pendiente para solicitud ID={}: {}",
                    requestId, ex.getMessage(), ex);
            request.markOrganizationSyncFailure(ex.getMessage());
            request.markRoleSyncFailure(ex.getMessage());
        } catch (IllegalStateException ex) {
            log.warn("[APPROVE] Sincronización pendiente para solicitud ID={}: {}",
                    requestId, ex.getMessage(), ex);
            request.markOrganizationSyncFailure(ex.getMessage());
            request.markRoleSyncFailure(ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("[APPROVE] Error inesperado al sincronizar usuario con organización Auth0 para solicitud ID={}: {}",
                    requestId, ex.getMessage(), ex);
            request.markOrganizationSyncFailure(ex.getMessage());
            request.markRoleSyncFailure(ex.getMessage());
        }
        JoinRequest saved = requests.save(request);
        // Se capturan los valores dentro de la transacción: el callback corre
        // después del commit y no debe tocar proxies perezosos.
        UUID complexId = saved.getComplex().getId();
        String complexName = saved.getComplex().getName();
        UUID savedRequestId = saved.getId();
        UUID applicantId = saved.getUserId();
        afterCommit(() -> decisions.publishApproved(complexId, savedRequestId, applicantId, complexName));
        return saved;
    }

    @Transactional
    public JoinRequest reject(UUID requestId, String jwt, String reason) {
        UUID adminId = identity.currentUserId(jwt);
        JoinRequest pending = requests.findById(requestId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Solicitud no encontrada"));
        if (!memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(adminId, pending.getComplex().getId(),
                MembershipRole.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "El administrador no tiene alcance sobre el conjunto");
        }
        JoinRequest rejected = transaction.reject(requestId, adminId, reason);
        UUID complexId = rejected.getComplex().getId();
        String complexName = rejected.getComplex().getName();
        UUID rejectedId = rejected.getId();
        UUID applicantId = rejected.getUserId();
        afterCommit(() -> decisions.publishRejected(complexId, rejectedId, applicantId, complexName, reason));
        return rejected;
    }

    @Transactional
    public CommunityMeResponse me(String jwt, String auth0Subject) {
        UUID userId = identity.currentUserId(jwt);
        List<JoinRequest> ownRequests = requests.findForUser(userId);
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
                        // No hay rol global que promover (los roles viven en las
                        // membresías): el flag de rol se cierra junto con la
                        // organización para que no quede pendiente para siempre.
                        request.markRoleSynchronized();
                        requests.save(request);
                    } catch (RuntimeException ex) {
                        request.markOrganizationSyncFailure(ex.getMessage());
                        requests.save(request);
                    }
                });
        List<Membership> membershipsForUser = memberships.findAllActiveWithComplexByUserId(userId);
        ownRequests = requests.findForUser(userId);
        return new CommunityMeResponse(
                membershipsForUser.stream().map(this::toSummary).toList(),
                ownRequests.stream().filter(r -> r.getStatus() == JoinRequestStatus.PENDING)
                        .map(this::toResponse).toList(),
                false);
    }

    /**
     * Publica la notificación de la decisión solo si la transacción en curso
     * confirma; sin transacción activa se publica de inmediato. Un fallo de
     * mensajería nunca se propaga: la decisión ya está persistida y la
     * notificación es informativa (mismo criterio que el arribo de visitante).
     */
    private void afterCommit(Runnable action) {
        Runnable guarded = () -> {
            try {
                action.run();
            } catch (RuntimeException ex) {
                log.warn("No se pudo publicar la notificación de la solicitud de vinculación", ex);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    guarded.run();
                }
            });
        } else {
            guarded.run();
        }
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

package co.edu.unicauca.identity_service.service;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.config.Auth0Properties;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * Autoridad sobre Auth0 Organizations en UrbanGuard (identity es el único
 * consumidor de la Management API, sección 16).
 *
 * <p><strong>Creación.</strong> Crea la organización, agrega al usuario del JWT
 * como miembro y le asigna el rol ADMIN (hardcodeado vía {@code app.auth0.admin-role-id};
 * el frontend jamás envía rol). Estrategia de consistencia "Auth0 primero, DB
 * después" (§19): la escritura en PostgreSQL la hace community-service DESPUÉS de
 * este endpoint. Si falla agregar miembro o asignar rol, se compensa eliminando la
 * organización (rollback completo) y se relanza.
 *
 * <p><strong>Idempotencia.</strong> Si al crear ya existe una organización con el
 * mismo slug (reintento), se reutiliza por {@code name} y se completa la membresía
 * y el rol.
 *
 * <p><strong>Eliminación (compensación).</strong> Solo el portador del JWT que ES
 * miembro de la organización puede eliminarla: evita que cualquier usuario autenticado
 * borre organizaciones ajenas.
 */
@Service
public class Auth0OrganizationService {

    private static final Logger log = LoggerFactory.getLogger(Auth0OrganizationService.class);

    private final Auth0Client auth0Client;
    private final Auth0Properties props;

    public Auth0OrganizationService(Auth0Client auth0Client, Auth0Properties props) {
        this.auth0Client = auth0Client;
        this.props = props;
    }

    /** Crear org + miembro (el portador del JWT) + rol ADMIN. Devuelve el org id. */
    public String createForUser(String auth0Subject, String name, String displayName) {
        if (auth0Subject == null || auth0Subject.isBlank()) {
            throw new InvalidAuthenticatedSubjectException();
        }

        String organizationId = createOrReuse(name, displayName);
        try {
            auth0Client.addOrganizationMember(organizationId, auth0Subject);
            auth0Client.assignOrganizationRole(organizationId, auth0Subject, adminRoleId());
        } catch (RuntimeException e) {
            // Compensación interna: ninguna organización a medias queda en Auth0.
            try {
                auth0Client.deleteOrganization(organizationId);
            } catch (RuntimeException cleanup) {
                log.error("Org {} creada parcialmente y no se pudo eliminar al compensar; "
                        + "quedará huérfana (limpiar por metadata source=urbanguard)", organizationId, cleanup);
            }
            throw e;
        }
        log.info("Organization {} creada con ADMIN para {}", organizationId, auth0Subject);
        return organizationId;
    }

    /** Compensación invocada por community-service cuando falla la persistencia local. */
    public void delete(String organizationId, String callerAuth0Subject) {
        if (!auth0Client.isOrganizationMember(organizationId, callerAuth0Subject)) {
            throw new AccessDeniedException("El solicitante no es miembro de la organización");
        }
        auth0Client.deleteOrganization(organizationId);
        log.info("Organization {} eliminada por compensación", organizationId);
    }

    /** Agrega idempotentemente un usuario a la organización con rol RESIDENT (compatibilidad). */
    public void addMember(String organizationId, String auth0Subject) {
        addMember(organizationId, auth0Subject, "RESIDENT");
    }

    /**
     * Agrega idempotentemente un usuario a la organización del conjunto y le
     * asigna el rol de Organization indicado ({@code RESIDENT}/{@code GUARD}/{@code ADMIN}).
     */
    public void addMember(String organizationId, String auth0Subject, String rol) {
        if (organizationId == null || organizationId.isBlank()
                || auth0Subject == null || auth0Subject.isBlank()) {
            throw new IllegalArgumentException("La organización y el usuario son obligatorios");
        }
        String effectiveRole = (rol == null || rol.isBlank()) ? "RESIDENT" : rol.trim().toUpperCase();
        // Valida el rol antes de mutar Auth0.
        String roleId = organizationRoleId(effectiveRole);
        log.info("[AUTH0-ORG] Intentando agregar miembro: auth0Subject={} a orgId={} con rol={}",
                auth0Subject, organizationId, effectiveRole);
        if (!auth0Client.isOrganizationMember(organizationId, auth0Subject)) {
            try {
                auth0Client.addOrganizationMember(organizationId, auth0Subject);
                log.info("[AUTH0-ORG] Usuario {} agregado exitosamente a la org {}", auth0Subject, organizationId);
            } catch (co.edu.unicauca.identity_service.exception.Auth0Exception e) {
                if (org.springframework.http.HttpStatus.CONFLICT.equals(e.getStatus())) {
                    log.info("[AUTH0-ORG] El usuario {} ya era miembro de la org {} (HTTP 409 idempotente)", auth0Subject, organizationId);
                } else {
                    log.error("[AUTH0-ORG] Error de Auth0 al agregar usuario {} a la org {}: status={}, code={}, msg={}",
                            auth0Subject, organizationId, e.getStatus(), e.getCode(), e.getMessage());
                    throw e;
                }
            }
        } else {
            log.info("[AUTH0-ORG] El usuario {} ya era miembro de la org {} (verificado previa consulta)", auth0Subject, organizationId);
        }

        if (roleId != null && !roleId.isBlank()) {
            try {
                log.info("[AUTH0-ORG] Asignando rol de org {} ({}) a usuario {} en org {}",
                        effectiveRole, roleId, auth0Subject, organizationId);
                auth0Client.assignOrganizationRole(organizationId, auth0Subject, roleId);
                log.info("[AUTH0-ORG] Rol de org {} asignado exitosamente a {} en org {}",
                        effectiveRole, auth0Subject, organizationId);
            } catch (Exception e) {
                log.warn("[AUTH0-ORG] No se pudo asignar rol de org {} a {} en org {}: {}",
                        effectiveRole, auth0Subject, organizationId, e.getMessage());
            }
        }
    }

    private String organizationRoleId(String rol) {
        return switch (rol) {
            case "RESIDENT" -> props.residentRoleId();
            case "GUARD" -> props.guardRoleId();
            case "ADMIN" -> props.adminRoleId();
            default -> throw new IllegalArgumentException("Rol de organización inválido: " + rol);
        };
    }

    /** Crea la org; si el slug ya existe (reintento), la reutiliza. */
    private String createOrReuse(String name, String displayName) {
        try {
            return auth0Client.createOrganization(name, displayName);
        } catch (RuntimeException e) {
            return auth0Client.findOrganizationIdByName(name)
                    .orElseThrow(() -> e);
        }
    }

    private String adminRoleId() {
        if (props.adminRoleId() == null || props.adminRoleId().isBlank()) {
            throw new IllegalStateException("app.auth0.admin-role-id no está configurado");
        }
        return props.adminRoleId();
    }
}
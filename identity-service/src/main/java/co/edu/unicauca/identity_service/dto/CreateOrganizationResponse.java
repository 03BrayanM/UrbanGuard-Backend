package co.edu.unicauca.identity_service.dto;

/**
 * Respuesta a la creación de una Auth0 Organization: el id global de Auth0
 * ({@code org_xxxx}) que community-service persiste en el conjunto.
 */
public record CreateOrganizationResponse(String auth0OrganizationId) {
}
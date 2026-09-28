package co.edu.unicauca.identity_service.mapper;

import co.edu.unicauca.identity_service.dto.UserResponse;
import co.edu.unicauca.identity_service.entity.Usuario;

/**
 * Conversión entidad → DTO. Sin MapStruct: el catálogo es chico y una clase
 * explícita evita la dependencia de generación de código (regla de simplicidad §48).
 *
 * <p>Mal uso a evitar: exponer la entidad. {@code Usuario} tiene el id técnico,
 * hooks de ciclo de vida JPA y detalles internos que no deben filtrarse; el
 * controller solo ve {@link UserResponse}.
 */
public final class UserMapper {

    private UserMapper() {
    }

    public static UserResponse toResponse(Usuario u) {
        return toResponse(u, null);
    }

    public static UserResponse toResponse(Usuario u, Boolean created) {
        return new UserResponse(
                u.getPublicId(),
                u.getAuth0Subject(),
                u.getEmail(),
                u.getNombres(),
                u.getApellidos(),
                u.getTelefono(),
                u.isActivo(),
                u.getCreatedAt(),
                u.getUpdatedAt(),
                created);
    }
}

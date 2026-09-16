package co.edu.unicauca.identity_service.mapper;

import co.edu.unicauca.identity_service.dto.UpdateUserRequest;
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
        return new UserResponse(
                u.getUserId(),
                u.getEmail(),
                u.getNombres(),
                u.getApellidos(),
                u.getTelefono(),
                u.isActivo(),
                u.getCreatedAt(),
                u.getUpdatedAt());
    }

    /**
     * Aplica solo los campos no nulos del request sobre la entidad existente.
     * {@code null} en el request = "no cambiar este campo".
     */
    public static void applyUpdate(Usuario user, UpdateUserRequest req) {
        if (req.nombres() != null) {
            user.setNombres(req.nombres());
        }
        if (req.apellidos() != null) {
            user.setApellidos(req.apellidos());
        }
        if (req.telefono() != null) {
            user.setTelefono(req.telefono());
        }
    }
}
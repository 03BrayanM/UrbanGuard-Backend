package co.edu.unicauca.identity_service.validation;

import java.util.regex.Pattern;

import co.edu.unicauca.identity_service.exception.BadRequestException;

/**
 * Valida el formato de un subject de Auth0 que llega por {@code @PathVariable}
 * ({@code proveedor|identificador}). Se aplica antes de usarlo en consultas o
 * logs para descartar entradas con espacios, saltos de línea o caracteres de
 * control (log injection) sin rechazar IDs legítimos.
 */
public final class UserIdValidator {

    private static final Pattern AUTH0_SUBJECT =
            Pattern.compile("[A-Za-z0-9._-]{1,64}\\|[A-Za-z0-9._-]{1,190}");

    private UserIdValidator() {
    }

    public static String validate(String userId) {
        if (userId == null || !AUTH0_SUBJECT.matcher(userId).matches()) {
            throw new BadRequestException("userId inválido: se esperaba el formato proveedor|identificador");
        }
        return userId;
    }
}

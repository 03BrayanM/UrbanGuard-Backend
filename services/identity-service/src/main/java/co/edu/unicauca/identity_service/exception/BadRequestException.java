package co.edu.unicauca.identity_service.exception;

import org.springframework.http.HttpStatus;

/**
 * Request semánticamente inválido (400). Existe para que una regla de negocio
 * rechazada por valor de parámetro caiga aquí con un mensaje claro, en vez del
 * catch-all 500 ({@code IllegalArgumentException} no tiene handler propio).
 */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}

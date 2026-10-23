package co.edu.unicauca.security_service.validation;

import co.edu.unicauca.security_service.exception.CheckpointApiException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

public final class StrictRequestValue {
    private StrictRequestValue() {}

    public static String text(JsonNode value) {
        if (value == null || value.isNull()) return null;
        if (!value.isString()) throw bad();
        return value.stringValue();
    }

    public static Boolean bool(JsonNode value) {
        if (value == null || !value.isBoolean()) throw bad();
        return value.booleanValue();
    }

    public static CheckpointApiException bad() {
        return new CheckpointApiException(HttpStatus.BAD_REQUEST, "Cuerpo inválido");
    }
}

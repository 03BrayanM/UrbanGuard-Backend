package co.edu.unicauca.community_service.validation;

import co.edu.unicauca.community_service.exception.ApiException;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** Deserialización estricta solo para los DTOs de onboarding. */
@Component
public class StrictRequestParser {

    private final ObjectMapper objectMapper;
    private final Validator validator;

    public StrictRequestParser(ObjectMapper objectMapper, Validator validator) {
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    public <T> T parse(String json, Class<T> type) {
        try {
            T result = objectMapper.readerFor(type)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(json);
            if (result == null || !validator.validate(result).isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Solicitud inválida");
            }
            return result;
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cuerpo de la petición inválido");
        }
    }
}

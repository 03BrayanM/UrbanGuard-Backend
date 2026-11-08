package co.edu.unicauca.identity_service.controller;

import co.edu.unicauca.identity_service.dto.PasswordResetRequest;
import co.edu.unicauca.identity_service.dto.PasswordResetResponse;
import co.edu.unicauca.identity_service.service.PasswordResetService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class PasswordResetController {

    private static final String ACCEPTED_MESSAGE =
            "Si el correo está asociado a una cuenta, recibirás instrucciones para restablecer tu contraseña. "
                    + "Revisa tu bandeja de entrada y la carpeta de correo no deseado.";

    private final PasswordResetService passwordResetService;

    public PasswordResetController(PasswordResetService passwordResetService) {
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/password-reset")
    public ResponseEntity<PasswordResetResponse> requestPasswordReset(
            @Valid @RequestBody PasswordResetRequest request) {
        passwordResetService.requestPasswordReset(request.email());
        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(new PasswordResetResponse(ACCEPTED_MESSAGE));
    }
}

package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.ExternalServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PasswordResetServiceTest {

    private Auth0Client auth0Client;
    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        auth0Client = org.mockito.Mockito.mock(Auth0Client.class);
        service = new PasswordResetService(auth0Client);
    }

    @Test
    void delegatesTrimmedEmailWithoutLookingUpLocalAccount() {
        service.requestPasswordReset(" user@example.com ");

        verify(auth0Client).requestPasswordReset("user@example.com");
        verifyNoMoreInteractions(auth0Client);
    }

    @Test
    void normalizesProviderErrorsWithoutLeakingEmailOrProviderDetails() {
        org.mockito.Mockito.doThrow(new Auth0Exception(
                HttpStatus.BAD_GATEWAY, "Provider error for user@example.com", "user_not_found"))
                .when(auth0Client).requestPasswordReset("user@example.com");

        assertThatThrownBy(() -> service.requestPasswordReset("user@example.com"))
                .isInstanceOf(ExternalServiceException.class)
                .satisfies(error -> {
                    ExternalServiceException external = (ExternalServiceException) error;
                    assertThat(external.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(external.getMessage()).doesNotContain("user@example.com", "Provider error");
                });
    }

    @Test
    void preservesServiceUnavailableStatusWithGenericMessage() {
        org.mockito.Mockito.doThrow(new Auth0Exception(
                HttpStatus.SERVICE_UNAVAILABLE, "Missing client secret"))
                .when(auth0Client).requestPasswordReset("user@example.com");

        assertThatThrownBy(() -> service.requestPasswordReset("user@example.com"))
                .isInstanceOf(ExternalServiceException.class)
                .satisfies(error -> {
                    ExternalServiceException external = (ExternalServiceException) error;
                    assertThat(external.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(external.getMessage()).doesNotContain("client secret");
                });
    }
}

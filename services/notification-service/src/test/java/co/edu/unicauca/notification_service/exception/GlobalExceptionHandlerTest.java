package co.edu.unicauca.notification_service.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class GlobalExceptionHandlerTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

	@Test
	void mapsEachHandlerToItsStatus() {
		HttpServletRequest request = request();

		assertThat(handler.handleApi(new ApiException(HttpStatus.CONFLICT, "choque"), request).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(handler.handleUnreadable(mockHttpMessageNotReadable(), request).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(handler.handleTypeMismatch(
				new MethodArgumentTypeMismatchException("x", String.class, "id", null, null), request)
				.getBody().message()).contains("id");
		assertThat(handler.handleIntegrity(integrityFailure(), request).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(handler.handleAccessDenied(new AccessDeniedException("no"), request).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(handler.handleNotFound(mock(NoResourceFoundException.class), request).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		ResponseEntity<ApiError> generic = handler.handleGeneric(new RuntimeException("secreto"), request);
		assertThat(generic.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(generic.getBody().message()).doesNotContain("secreto");
	}

	@Test
	void handlesIllegalArgumentAsBadRequest() {
		HttpServletRequest request = request();
		ResponseEntity<ApiError> response = handler.handleGeneric(new IllegalArgumentException("bad"), request);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(response.getBody().message()).isEqualTo("Error interno del servicio");
	}

	@Test
	void validationHandlerWithNoFieldErrors() {
		MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
		BindingResult binding = mock(BindingResult.class);
		when(ex.getBindingResult()).thenReturn(binding);
		when(binding.getFieldErrors()).thenReturn(List.of());
		ResponseEntity<ApiError> response = handler.handleValidation(ex, request());
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody().message()).isNotBlank();
	}

	@Test
	void preservesExplicitHttpStatusInsteadOfTurningItInto500() {
		HttpServletRequest request = request();

		ResponseEntity<ApiError> unauthorized = handler.handleResponseStatus(
				new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED, "token inválido"),
				request);
		assertThat(unauthorized.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(unauthorized.getBody().message()).isEqualTo("token inválido");

		ResponseEntity<ApiError> missing = handler.handleMissingParameter(
				new org.springframework.web.bind.MissingServletRequestParameterException("conjuntoId", "UUID"),
				request);
		assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(missing.getBody().message()).contains("conjuntoId");
	}

	@Test
	void validationHandlerListsFieldErrors() {
		MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
		BindingResult binding = mock(BindingResult.class);
		when(ex.getBindingResult()).thenReturn(binding);
		when(binding.getFieldErrors()).thenReturn(List.of(new FieldError("obj", "fcmToken", "no debe estar vacío")));

		ResponseEntity<ApiError> response = handler.handleValidation(ex, request());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody().message()).contains("fcmToken");
	}

	private HttpServletRequest request() {
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRequestURI()).thenReturn("/x");
		return request;
	}

	private org.springframework.http.converter.HttpMessageNotReadableException mockHttpMessageNotReadable() {
		return mock(org.springframework.http.converter.HttpMessageNotReadableException.class);
	}

	private org.springframework.dao.DataIntegrityViolationException integrityFailure() {
		org.springframework.dao.DataIntegrityViolationException ex =
				mock(org.springframework.dao.DataIntegrityViolationException.class);
		when(ex.getMostSpecificCause()).thenReturn(new RuntimeException("dup"));
		return ex;
	}
}

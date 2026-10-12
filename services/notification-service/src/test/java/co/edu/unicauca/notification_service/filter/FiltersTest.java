package co.edu.unicauca.notification_service.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

class FiltersTest {

	@Test
	void propagatesIncomingCorrelationId() throws Exception {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		FilterChain chain = mock(FilterChain.class);
		when(request.getHeader("X-Correlation-ID")).thenReturn("abc-123");

		new CorrelationIdFilter().doFilter(request, response, chain);

		verify(chain).doFilter(request, response);
		verify(response).setHeader("X-Correlation-ID", "abc-123");
	}

	@Test
	void generatesCorrelationIdWhenMissingOrBlank() throws Exception {
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		FilterChain chain = mock(FilterChain.class);
		when(request.getHeader("X-Correlation-ID")).thenReturn(null, "   ");

		new CorrelationIdFilter().doFilter(request, response, chain);
		new CorrelationIdFilter().doFilter(request, response, chain);

		ArgumentCaptor<String> ids = ArgumentCaptor.forClass(String.class);
		verify(response, times(2)).setHeader(eq("X-Correlation-ID"), ids.capture());
		assertThat(ids.getAllValues()).doesNotContainNull();
		assertThat(ids.getAllValues().get(0)).isNotBlank();
		assertThat(ids.getAllValues().get(1)).isNotBlank();
	}

	@Test
	void loggingFilterRunsWithoutAuthentication() throws Exception {
		SecurityContextHolder.clearContext();
		HttpServletRequest request = mock(HttpServletRequest.class);
		HttpServletResponse response = mock(HttpServletResponse.class);
		FilterChain chain = mock(FilterChain.class);
		when(request.getMethod()).thenReturn("GET");
		when(request.getRequestURI()).thenReturn("/actuator/health");

		new RequestLoggingFilter().doFilter(request, response, chain);

		verify(chain).doFilter(request, response);
	}

	@Test
	void loggingFilterReadsJwtSubject() throws Exception {
		Jwt jwt = mock(Jwt.class);
		when(jwt.getSubject()).thenReturn("auth0|u");
		SecurityContextHolder.getContext().setAuthentication(
				new UsernamePasswordAuthenticationToken(jwt, null, java.util.List.of()));
		try {
			HttpServletRequest request = mock(HttpServletRequest.class);
			HttpServletResponse response = mock(HttpServletResponse.class);
			FilterChain chain = mock(FilterChain.class);

			new RequestLoggingFilter().doFilter(request, response, chain);

			verify(chain).doFilter(request, response);
		} finally {
			SecurityContextHolder.clearContext();
		}
	}
}

package co.edu.unicauca.security_service.client;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class IdentityClient {
    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final RestClient client;
    private final String internalKey;

    public IdentityClient(@Value("${app.identity.url:http://localhost:8081}") String url,
            @Value("${app.identity.internal-key:${INTERNAL_SHARED_SECRET:}}") String internalKey) {
        this.client = RestClient.builder().baseUrl(url).build();
        this.internalKey = internalKey;
    }

    public String guardName(UUID publicId) {
        if (publicId == null || internalKey == null || internalKey.isBlank()) return null;
        try {
            UserDetails user = client.get()
                    .uri("/api/users/internal/{publicId}", publicId)
                    .header(INTERNAL_KEY_HEADER, internalKey)
                    .retrieve()
                    .body(UserDetails.class);
            if (user == null) return null;
            return join(user.nombres(), user.apellidos());
        } catch (RestClientException ex) {
            return null;
        }
    }

    private static String join(String nombres, String apellidos) {
        String first = nombres == null ? "" : nombres.trim();
        String last = apellidos == null ? "" : apellidos.trim();
        return (first + " " + last).trim();
    }

    public record UserDetails(String publicId, String email, String nombres, String apellidos) { }
}

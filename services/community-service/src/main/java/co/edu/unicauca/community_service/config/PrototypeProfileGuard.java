package co.edu.unicauca.community_service.config;

import java.util.Arrays;
import java.util.List;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class PrototypeProfileGuard {

    public PrototypeProfileGuard(Environment environment) {
        List<String> profiles = Arrays.asList(environment.getActiveProfiles());
        if (profiles.contains("prototype") && profiles.contains("prod")) {
            throw new IllegalStateException(
                    "El perfil prototype no puede activarse junto con prod en community-service");
        }
    }
}

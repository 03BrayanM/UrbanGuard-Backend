package co.edu.unicauca.community_service.service;

import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class VisitorInvitationTokenGenerator {
    static final int TOKEN_BYTES = 16;
    static final int TOKEN_LENGTH = 22;

    private final SecureRandom random;

    @Autowired
    public VisitorInvitationTokenGenerator() {
        this(new SecureRandom());
    }

    VisitorInvitationTokenGenerator(SecureRandom random) {
        this.random = random;
    }

    public String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}

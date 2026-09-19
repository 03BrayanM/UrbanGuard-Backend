package co.edu.unicauca.community_service.service.activation;

public interface ActivationCodeVerifier {
    void verify(String code);
}

package co.edu.unicauca.community_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;
import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.dto.request.MembershipAuthorizationRequest;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

class MembershipAuthorizationControllerTest {
    private final IdentityClient identity = mock(IdentityClient.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final StrictRequestParser parser = mock(StrictRequestParser.class);
    private final MembershipAuthorizationController controller = new MembershipAuthorizationController(
            identity, memberships, parser, "shared-test-key");
    private final UUID complex = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final Jwt jwt = Jwt.withTokenValue("original-jwt").header("alg", "none").claim("sub", "user").build();

    @Test
    void usesBearerResolvedActorAndLocalAdminMembership() {
        when(parser.parse("{\"requiredRole\":\"ADMIN\"}", MembershipAuthorizationRequest.class))
                .thenReturn(new MembershipAuthorizationRequest("ADMIN"));
        when(identity.currentUserId("original-jwt")).thenReturn(actor);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(actor, complex, MembershipRole.ADMIN)).thenReturn(true);
        var response = controller.authorize(complex, "shared-test-key", "{\"requiredRole\":\"ADMIN\"}", jwt);
        assertThat(response.actorUserId()).isEqualTo(actor);
        assertThat(response.authorized()).isTrue();
        verify(memberships).existsByUserIdAndComplex_IdAndRoleAndActiveTrue(actor, complex, MembershipRole.ADMIN);
    }

    @Test
    void rejectsMissingOrIncorrectInternalKey() {
        assertThatThrownBy(() -> controller.authorize(complex, null, "{}", jwt))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> controller.authorize(complex, "wrong", "{}", jwt))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void deniesNonAdminAndPropagatesIdentityFailure() {
        when(parser.parse("{}", MembershipAuthorizationRequest.class)).thenReturn(new MembershipAuthorizationRequest("ADMIN"));
        when(identity.currentUserId("original-jwt")).thenReturn(actor);
        assertThat(controller.authorize(complex, "shared-test-key", "{}", jwt).authorized()).isFalse();
        when(identity.currentUserId("original-jwt")).thenThrow(new ApiException(HttpStatus.BAD_GATEWAY, "Identity unavailable"));
        assertThatThrownBy(() -> controller.authorize(complex, "shared-test-key", "{}", jwt))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void authorizesGuardFromLocalMembership() {
        when(parser.parse("{}", MembershipAuthorizationRequest.class)).thenReturn(new MembershipAuthorizationRequest("GUARD"));
        when(identity.currentUserId("original-jwt")).thenReturn(actor);
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(actor, complex, MembershipRole.GUARD)).thenReturn(true);
        assertThat(controller.authorize(complex, "shared-test-key", "{}", jwt).authorized()).isTrue();
        verify(memberships).existsByUserIdAndComplex_IdAndRoleAndActiveTrue(actor, complex, MembershipRole.GUARD);
    }

    @Test
    void rejectsRoleOutsideAllowlist() {
        when(parser.parse("{}", MembershipAuthorizationRequest.class)).thenReturn(new MembershipAuthorizationRequest("RESIDENT"));
        assertThatThrownBy(() -> controller.authorize(complex, "shared-test-key", "{}", jwt))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}

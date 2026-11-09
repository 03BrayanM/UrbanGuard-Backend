package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ApartmentCensusAccessTest {
    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String JWT = "token";

    private IdentityClient identity;
    private ResidentialComplexRepository complexes;
    private MembershipRepository memberships;
    private ApartmentCensusAccess access;

    @BeforeEach
    void setUp() {
        identity = mock(IdentityClient.class);
        complexes = mock(ResidentialComplexRepository.class);
        memberships = mock(MembershipRepository.class);
        access = new ApartmentCensusAccess(identity, complexes, memberships);
        when(complexes.existsById(COMPLEX_ID)).thenReturn(true);
        when(identity.currentUserId(JWT)).thenReturn(USER_ID);
    }

    @Test
    void activeGuardCanReadActiveResidents() {
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                USER_ID, COMPLEX_ID, MembershipRole.GUARD)).thenReturn(true);

        assertThatCode(() -> access.requireAccess(COMPLEX_ID, JWT, "activos")).doesNotThrowAnyException();
    }

    @Test
    void guardCannotReadInactiveOrAllResidents() {
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                USER_ID, COMPLEX_ID, MembershipRole.GUARD)).thenReturn(true);

        assertThatThrownBy(() -> access.requireAccess(COMPLEX_ID, JWT, "todos"))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminCanReadAllResidentStatuses() {
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrue(
                USER_ID, COMPLEX_ID, MembershipRole.ADMIN)).thenReturn(true);

        assertThatCode(() -> access.requireAccess(COMPLEX_ID, JWT, "todos")).doesNotThrowAnyException();
    }

    @Test
    void usersWithoutActiveMembershipAreDenied() {
        assertThatThrownBy(() -> access.requireAccess(COMPLEX_ID, JWT, "activos"))
                .isInstanceOf(ApiException.class)
                .extracting(error -> ((ApiException) error).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }
}

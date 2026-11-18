package co.edu.unicauca.community_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.dto.request.PackageRecipientAuthorizationRequest;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.validation.StrictRequestParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PackageRecipientAuthorizationControllerTest {
    private final UnitRepository units = mock(UnitRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final StrictRequestParser parser = mock(StrictRequestParser.class);
    private final PackageRecipientAuthorizationController controller =
            new PackageRecipientAuthorizationController(units, memberships, parser, "shared-test-key");
    private final UUID complex = UUID.randomUUID();
    private final UUID unit = UUID.randomUUID();
    private final UUID resident = UUID.randomUUID();
    private final String body = "{\"unitId\":\"" + unit + "\",\"residentId\":\"" + resident + "\"}";

    @Test
    void authorizesActiveResidentWhoseUnitBelongsToTheComplex() {
        when(parser.parse(body, PackageRecipientAuthorizationRequest.class))
                .thenReturn(new PackageRecipientAuthorizationRequest(unit, resident));
        when(units.findByIdAndComplex_Id(unit, complex)).thenReturn(Optional.of(mock(Unit.class)));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
                resident, complex, MembershipRole.RESIDENT, unit)).thenReturn(true);

        assertThat(controller.authorize(complex, "shared-test-key", body).authorized()).isTrue();
        verify(memberships).existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
                resident, complex, MembershipRole.RESIDENT, unit);
    }

    @Test
    void rejectsUnitThatDoesNotBelongToTheComplex() {
        when(parser.parse(body, PackageRecipientAuthorizationRequest.class))
                .thenReturn(new PackageRecipientAuthorizationRequest(unit, resident));
        when(units.findByIdAndComplex_Id(unit, complex)).thenReturn(Optional.empty());

        assertThat(controller.authorize(complex, "shared-test-key", body).authorized()).isFalse();
    }

    @Test
    void rejectsResidentWithoutActiveMembershipInTheUnit() {
        when(parser.parse(body, PackageRecipientAuthorizationRequest.class))
                .thenReturn(new PackageRecipientAuthorizationRequest(unit, resident));
        when(units.findByIdAndComplex_Id(unit, complex)).thenReturn(Optional.of(mock(Unit.class)));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
                resident, complex, MembershipRole.RESIDENT, unit)).thenReturn(false);

        assertThat(controller.authorize(complex, "shared-test-key", body).authorized()).isFalse();
    }

    @Test
    void rejectsProvisionalRecipientWithoutMembership() {
        when(parser.parse(body, PackageRecipientAuthorizationRequest.class))
                .thenReturn(new PackageRecipientAuthorizationRequest(unit, resident));
        when(units.findByIdAndComplex_Id(unit, complex)).thenReturn(Optional.of(mock(Unit.class)));
        when(memberships.existsByUserIdAndComplex_IdAndRoleAndActiveTrueAndUnitReference_Id(
                resident, complex, MembershipRole.RESIDENT, unit)).thenReturn(false);

        assertThat(controller.authorize(complex, "shared-test-key", body).authorized()).isFalse();
    }

    @Test
    void rejectsMissingOrIncorrectInternalKey() {
        assertThatThrownBy(() -> controller.authorize(complex, null, body))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> controller.authorize(complex, "wrong", body))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void failsClosedWhenInternalKeyIsNotConfigured() {
        var unconfigured = new PackageRecipientAuthorizationController(units, memberships, parser, "");
        assertThatThrownBy(() -> unconfigured.authorize(complex, "shared-test-key", body))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}

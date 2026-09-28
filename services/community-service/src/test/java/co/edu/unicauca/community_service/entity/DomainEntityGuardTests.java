package co.edu.unicauca.community_service.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class DomainEntityGuardTests {

    private static final UUID USER_ID = UUID.randomUUID();

    private static ResidentialComplex complex() {
        return new ResidentialComplex("Conjunto Test", "Calle 1 # 2-3", "Popayán", 10);
    }

    // ---- Unit ----

    @Test
    void unitShouldTrimAndNormalizeTheIdentifier() {
        Unit unit = new Unit(complex(), "  101  ");

        assertThat(unit.getIdentifier()).isEqualTo("101");
        assertThat(unit.getId()).isNotNull();
    }

    @Test
    void unitShouldRejectABlankIdentifier() {
        assertThatThrownBy(() -> new Unit(complex(), "   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("La unidad es obligatoria");
    }

    @Test
    void unitShouldRejectANullIdentifier() {
        assertThatThrownBy(() -> new Unit(complex(), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("La unidad es obligatoria");
    }

    @Test
    void unitShouldRejectANullComplex() {
        assertThatThrownBy(() -> new Unit(null, "101"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("El conjunto es obligatorio");
    }

    // ---- ResidentialComplex ----

    @Test
    void complexWithoutAuth0OrganizationShouldBeAccepted() {
        ResidentialComplex complex = new ResidentialComplex("Conjunto", "Calle 1", "Popayán", 5);

        assertThat(complex.getAuth0OrganizationId()).isNull();
        assertThat(complex.getNumberOfUnits()).isEqualTo(5);
        assertThat(complex.getId()).isNotNull();
    }

    @Test
    void complexShouldRejectNonPositiveUnitCounts() {
        assertThatThrownBy(() -> new ResidentialComplex("C", "A", "P", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El número de unidades debe ser positivo");
        assertThatThrownBy(() -> new ResidentialComplex("C", "A", "P", -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El número de unidades debe ser positivo");
    }

    @Test
    void complexShouldRejectANullUnitCount() {
        assertThatThrownBy(() -> new ResidentialComplex("C", "A", "P", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("El número de unidades debe ser positivo");
    }

    @Test
    void complexShouldRejectMissingMandatoryFields() {
        assertThatThrownBy(() -> new ResidentialComplex(null, "C", "A", "P", 5, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("El id es obligatorio");
        assertThatThrownBy(() -> new ResidentialComplex(UUID.randomUUID(), null, "A", "P", 5, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("El nombre es obligatorio");
        assertThatThrownBy(() -> new ResidentialComplex(UUID.randomUUID(), "C", null, "P", 5, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("La dirección es obligatoria");
        assertThatThrownBy(() -> new ResidentialComplex(UUID.randomUUID(), "C", "A", null, 5, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("La ciudad es obligatoria");
    }

    // ---- Membership ----

    @Test
    void membershipShouldRequireARole() {
        assertThatThrownBy(() -> new Membership(USER_ID, complex(), null, "101"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("La membresía requiere un rol");
    }

    @Test
    void residentMembershipShouldRequireAUnit() {
        assertThatThrownBy(() -> new Membership(USER_ID, complex(), MembershipRole.RESIDENT, "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("La membresía RESIDENT requiere una unidad");
    }

    @Test
    void nonResidentMembershipShouldNotRequireAUnit() {
        Membership membership = new Membership(USER_ID, complex(), MembershipRole.ADMIN, null);

        assertThat(membership.getRole()).isEqualTo(MembershipRole.ADMIN);
        assertThat(membership.getUnit()).isNull();
        assertThat(membership.getUnitReference()).isNull();
    }

    @Test
    void setUnitReferenceShouldMirrorTheIdentifierAndClearItWhenNull() {
        ResidentialComplex complex = complex();
        Membership membership = new Membership(USER_ID, complex, MembershipRole.RESIDENT, "101");

        membership.setUnitReference(new Unit(complex, "202"));
        assertThat(membership.getUnitReference()).isNotNull();
        assertThat(membership.getUnit()).isEqualTo("202");

        membership.setUnitReference(null);
        assertThat(membership.getUnitReference()).isNull();
        assertThat(membership.getUnit()).isNull();
    }

    @Test
    void membershipShouldRejectAMissingUserOrComplex() {
        assertThatThrownBy(() -> new Membership(null, complex(), MembershipRole.ADMIN, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("El usuario es obligatorio");
        assertThatThrownBy(() -> new Membership(USER_ID, null, MembershipRole.ADMIN, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("El conjunto es obligatorio");
    }

    // ---- JoinCode ----

    @Test
    void joinCodeShouldExpireThirtyMinutesAfterCreation() {
        Instant createdAt = Instant.parse("2026-09-27T10:00:00Z");
        JoinCode code = new JoinCode(complex(), "hash-abc", createdAt);

        assertThat(code.getStatus()).isEqualTo(JoinCodeStatus.ACTIVE);
        assertThat(code.getExpiresAt()).isEqualTo(createdAt.plusSeconds(30 * 60));
        assertThat(code.isValidAt(createdAt.plusSeconds(60))).isTrue();
        assertThat(code.getRevokedAt()).isNull();
    }

    @Test
    void revokedJoinCodeShouldNoLongerBeValid() {
        JoinCode code = new JoinCode(complex(), "hash-abc", Instant.parse("2026-09-27T10:00:00Z"));

        code.revoke(Instant.parse("2026-09-27T10:05:00Z"));

        assertThat(code.getStatus()).isEqualTo(JoinCodeStatus.REVOKED);
        assertThat(code.getRevokedAt()).isEqualTo(Instant.parse("2026-09-27T10:05:00Z"));
        assertThat(code.isValidAt(Instant.parse("2026-09-27T10:06:00Z"))).isFalse();
    }
}

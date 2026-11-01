package co.edu.unicauca.community_service.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PqrsStateTest {

    private static final Instant NOW = Instant.parse("2026-10-30T18:00:00Z");

    private static Pqrs pqrs() {
        return new Pqrs(UUID.randomUUID(),
                new ResidentialComplex(UUID.randomUUID(), "Conjunto", "Calle 1", "Popayán", 10, null),
                UUID.randomUUID(), PqrsType.CLAIM, "Título", "Cuerpo", NOW);
    }

    @Test
    void resolvesEveryPersistedStatus() {
        assertThat(PqrsState.of(PqrsStatus.SUBMITTED).status()).isEqualTo(PqrsStatus.SUBMITTED);
        assertThat(PqrsState.of(PqrsStatus.IN_REVIEW).status()).isEqualTo(PqrsStatus.IN_REVIEW);
        assertThat(PqrsState.of(PqrsStatus.IN_PROGRESS).status()).isEqualTo(PqrsStatus.IN_PROGRESS);
        assertThat(PqrsState.of(PqrsStatus.RESOLVED).status()).isEqualTo(PqrsStatus.RESOLVED);
        assertThat(PqrsState.of(PqrsStatus.REJECTED).status()).isEqualTo(PqrsStatus.REJECTED);
        assertThat(PqrsState.of(PqrsStatus.CLOSED).status()).isEqualTo(PqrsStatus.CLOSED);
    }

    @Test
    void rejectsNullStatus() {
        assertThatThrownBy(() -> PqrsState.of(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("status");
    }

    @Test
    void openStatesAllowOnlyAdminTargets() {
        PqrsState submitted = PqrsState.of(PqrsStatus.SUBMITTED);
        PqrsState inReview = PqrsState.of(PqrsStatus.IN_REVIEW);

        assertThat(submitted.allowedTargets()).containsExactlyInAnyOrder(
                PqrsStatus.IN_PROGRESS, PqrsStatus.RESOLVED, PqrsStatus.REJECTED);
        assertThat(inReview.allowedTargets()).isEqualTo(submitted.allowedTargets());
        assertThat(submitted.canTransitionTo(PqrsStatus.SUBMITTED)).isFalse();
        assertThat(inReview.canTransitionTo(null)).isFalse();
    }

    @Test
    void inProgressAllowsRepeatingItself() {
        PqrsState inProgress = PqrsState.of(PqrsStatus.IN_PROGRESS);

        assertThat(inProgress.allowedTargets()).containsExactlyInAnyOrder(
                PqrsStatus.IN_PROGRESS, PqrsStatus.RESOLVED, PqrsStatus.REJECTED);
        assertThat(inProgress.canTransitionTo(PqrsStatus.IN_PROGRESS)).isTrue();
    }

    @Test
    void terminalStatesHaveNoTargets() {
        for (PqrsStatus status : new PqrsStatus[]{PqrsStatus.RESOLVED, PqrsStatus.REJECTED, PqrsStatus.CLOSED}) {
            PqrsState state = PqrsState.of(status);
            assertThat(state.allowedTargets()).isEmpty();
            assertThat(state.canTransitionTo(PqrsStatus.IN_PROGRESS)).isFalse();
        }
    }

    @Test
    void enteringStatesHasNoUnexpectedSideEffects() {
        Pqrs pqrs = pqrs();

        for (PqrsStatus status : PqrsStatus.values()) {
            PqrsState.of(status).onEnter(pqrs, NOW);
        }

        assertThat(pqrs.getResolvedAt()).isNotNull();
    }
}

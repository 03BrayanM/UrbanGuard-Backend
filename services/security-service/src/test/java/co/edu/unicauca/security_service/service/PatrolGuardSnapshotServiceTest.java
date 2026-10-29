package co.edu.unicauca.security_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.security_service.client.IdentityGuardClient;
import co.edu.unicauca.security_service.client.IdentityGuardClient.GuardProfile;
import co.edu.unicauca.security_service.entity.PatrolGuardSnapshot;
import co.edu.unicauca.security_service.repository.PatrolGuardSnapshotRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PatrolGuardSnapshotServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final Instant PREVIOUS_SYNC = NOW.minusSeconds(86_400);
    private static final GuardProfile JESUS = new GuardProfile("Jesus", "Zuñiga", "Jesus Zuñiga", null,
            "jesus@gmail.com");

    private PatrolGuardSnapshotRepository repository;
    private IdentityGuardClient client;
    private PatrolGuardSnapshotService service;
    private UUID guardId;
    private UUID complexId;

    @BeforeEach
    void setUp() {
        repository = mock(PatrolGuardSnapshotRepository.class);
        client = mock(IdentityGuardClient.class);
        service = new PatrolGuardSnapshotService(repository, client, Clock.fixed(NOW, ZoneOffset.UTC));
        guardId = UUID.randomUUID();
        complexId = UUID.randomUUID();
    }

    @Test
    void refreshesPlaceholderSnapshotOnDemand() {
        PatrolGuardSnapshot placeholder = new PatrolGuardSnapshot(guardId, complexId, null, null, "Vigilante",
                null, null, PREVIOUS_SYNC, PREVIOUS_SYNC);
        when(repository.findById(guardId)).thenReturn(Optional.of(placeholder));
        when(client.findById(guardId)).thenReturn(JESUS);

        service.ensureGuard(guardId, complexId);

        assertThat(placeholder.fullName).isEqualTo("Jesus Zuñiga");
        assertThat(placeholder.firstName).isEqualTo("Jesus");
        assertThat(placeholder.lastName).isEqualTo("Zuñiga");
        assertThat(placeholder.email).isEqualTo("jesus@gmail.com");
        assertThat(placeholder.updatedAt).isEqualTo(NOW);
        assertThat(placeholder.syncedAt).isEqualTo(NOW);
        verify(repository).save(placeholder);
    }

    @Test
    void refreshesSnapshotWhoseNameIsStillTheGuardId() {
        PatrolGuardSnapshot placeholder = new PatrolGuardSnapshot(guardId, complexId, null, null,
                guardId.toString(), null, null, PREVIOUS_SYNC, PREVIOUS_SYNC);
        when(repository.findById(guardId)).thenReturn(Optional.of(placeholder));
        when(client.findById(guardId)).thenReturn(JESUS);

        service.ensureGuard(guardId, complexId);

        assertThat(placeholder.fullName).isEqualTo("Jesus Zuñiga");
        verify(repository).save(placeholder);
    }

    @Test
    void keepsRealNameWithoutCallingIdentity() {
        PatrolGuardSnapshot snapshot = new PatrolGuardSnapshot(guardId, complexId, "Jesus", "Zuñiga",
                "Jesus Zuñiga", null, "jesus@gmail.com", PREVIOUS_SYNC, PREVIOUS_SYNC);
        when(repository.findById(guardId)).thenReturn(Optional.of(snapshot));

        service.ensureGuard(guardId, complexId);

        verifyNoInteractions(client);
        verify(repository, never()).save(any());
    }

    @Test
    void keepsPlaceholderWhenIdentityCannotResolveIt() {
        PatrolGuardSnapshot placeholder = new PatrolGuardSnapshot(guardId, complexId, null, null, "Vigilante",
                null, null, PREVIOUS_SYNC, PREVIOUS_SYNC);
        when(repository.findById(guardId)).thenReturn(Optional.of(placeholder));
        when(client.findById(guardId)).thenReturn(null);

        service.ensureGuard(guardId, complexId);

        assertThat(placeholder.fullName).isEqualTo("Vigilante");
        verify(repository, never()).save(any());
    }

    @Test
    void fillsComplexIdWithoutTouchingTheName() {
        PatrolGuardSnapshot snapshot = new PatrolGuardSnapshot(guardId, null, "Jesus", "Zuñiga", "Jesus Zuñiga",
                null, "jesus@gmail.com", PREVIOUS_SYNC, PREVIOUS_SYNC);
        when(repository.findById(guardId)).thenReturn(Optional.of(snapshot));

        service.ensureGuard(guardId, complexId);

        assertThat(snapshot.complexId).isEqualTo(complexId);
        verifyNoInteractions(client);
        verify(repository).save(snapshot);
    }

    @Test
    void createsSnapshotWithRealNameWhenMissing() {
        when(repository.findById(guardId)).thenReturn(Optional.empty());
        when(client.findById(guardId)).thenReturn(JESUS);

        service.ensureGuard(guardId, complexId);

        ArgumentCaptor<PatrolGuardSnapshot> saved = ArgumentCaptor.forClass(PatrolGuardSnapshot.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().fullName).isEqualTo("Jesus Zuñiga");
        assertThat(saved.getValue().complexId).isEqualTo(complexId);
        assertThat(saved.getValue().syncedAt).isEqualTo(NOW);
    }

    @Test
    void createsPlaceholderWhenIdentityFailsOnFirstSync() {
        when(repository.findById(guardId)).thenReturn(Optional.empty());
        when(client.findById(guardId)).thenReturn(null);

        service.ensureGuard(guardId, complexId);

        ArgumentCaptor<PatrolGuardSnapshot> saved = ArgumentCaptor.forClass(PatrolGuardSnapshot.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().fullName).isEqualTo("Vigilante");
    }
}

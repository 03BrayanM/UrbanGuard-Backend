package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.client.IdentityGuardClient;
import co.edu.unicauca.security_service.entity.PatrolGuardSnapshot;
import co.edu.unicauca.security_service.repository.PatrolGuardSnapshotRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolGuardSnapshotService {
    private static final Logger log = LoggerFactory.getLogger(PatrolGuardSnapshotService.class);
    private static final String PLACEHOLDER_NAME = "Vigilante";

    private final PatrolGuardSnapshotRepository repository;
    private final IdentityGuardClient client;
    private final Clock clock;

    public PatrolGuardSnapshotService(PatrolGuardSnapshotRepository repository, IdentityGuardClient client,
            Clock clock) {
        this.repository = repository;
        this.client = client;
        this.clock = clock;
    }

    /**
     * Garantiza que exista un snapshot con el nombre del vigilante. Si la fila ya
     * existe pero quedó con el placeholder (sincronización previa fallida), se
     * reintenta la resolución bajo demanda; si identity no responde se conserva el
     * valor actual para no degradar la información.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureGuard(UUID guardId, UUID complexId) {
        if (guardId == null) {
            return;
        }
        Instant now = clock.instant();
        Optional<PatrolGuardSnapshot> existing = repository.findById(guardId);
        if (existing.isPresent()) {
            PatrolGuardSnapshot snapshot = existing.get();
            boolean changed = false;
            if (snapshot.complexId == null && complexId != null) {
                snapshot.complexId = complexId;
                snapshot.updatedAt = now;
                changed = true;
            }
            if (needsNameRefresh(snapshot)) {
                IdentityGuardClient.GuardProfile profile = resolve(guardId);
                if (profile != null) {
                    applyProfile(snapshot, profile, now);
                    changed = true;
                    log.info("Nombre de vigilante actualizado guardId={} fullName={}", guardId, profile.fullName());
                }
            }
            if (changed) {
                repository.save(snapshot);
            }
            return;
        }

        IdentityGuardClient.GuardProfile profile = resolve(guardId);
        if (profile != null) {
            repository.save(new PatrolGuardSnapshot(guardId, complexId, profile.firstName(), profile.lastName(),
                    profile.fullName(), profile.documentNumber(), profile.email(), now, now));
            return;
        }
        repository.save(new PatrolGuardSnapshot(guardId, complexId, null, null, PLACEHOLDER_NAME,
                null, null, now, now));
    }

    private IdentityGuardClient.GuardProfile resolve(UUID guardId) {
        try {
            return client.findById(guardId);
        } catch (Exception ex) {
            log.debug("No se pudo sincronizar guardia snapshot guardId={}", guardId, ex);
            return null;
        }
    }

    private static void applyProfile(PatrolGuardSnapshot snapshot, IdentityGuardClient.GuardProfile profile,
            Instant now) {
        snapshot.firstName = profile.firstName();
        snapshot.lastName = profile.lastName();
        snapshot.fullName = profile.fullName();
        snapshot.email = profile.email();
        snapshot.updatedAt = now;
        snapshot.syncedAt = now;
    }

    private static boolean needsNameRefresh(PatrolGuardSnapshot snapshot) {
        String fullName = snapshot.fullName;
        return fullName == null || fullName.isBlank() || PLACEHOLDER_NAME.equalsIgnoreCase(fullName)
                || isUuid(fullName);
    }

    private static boolean isUuid(String value) {
        if (value == null) {
            return false;
        }
        return value.matches("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    }
}

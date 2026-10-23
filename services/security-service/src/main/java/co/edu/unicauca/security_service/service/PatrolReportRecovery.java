package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.repository.PatrolReportRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PatrolReportRecovery {
    private static final Logger log = LoggerFactory.getLogger(PatrolReportRecovery.class);
    private final PatrolReportRepository repository;
    private final MediaStorage media;
    private final Clock clock;

    public PatrolReportRecovery(PatrolReportRepository repository, MediaStorage media, Clock clock) {
        this.repository = repository;
        this.media = media;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60000)
    public void reconcile() {
        Instant now = clock.instant();
        if (now == null) return;
        UUID claim = UUID.randomUUID();
        java.util.List<PatrolReportRepository.Reservation> stale;
        try { stale = repository.claimStale(claim, now, now.plusSeconds(120)); }
        catch (org.springframework.dao.DataAccessException ex) {
            log.debug("Base de datos no disponible para recuperar imágenes");
            return;
        }
        for (var request : stale) {
            try {
                if (media.find(request.publicId()).isPresent()) media.delete(request.publicId());
                repository.resetAfterCleanup(request.id(), claim, clock.instant());
            } catch (RuntimeException ex) {
                repository.deferCleanup(request.id(), claim, clock.instant());
                log.warn("Limpieza de imagen pendiente reportId={}", request.reportId());
            }
        }
        repository.deleteExpired(now);
    }
}

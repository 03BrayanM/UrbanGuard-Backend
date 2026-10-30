package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.client.IdentityClient;
import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.dto.request.CreatePatrolReportRequest;
import co.edu.unicauca.security_service.entity.PatrolReport;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolReportRepository;
import co.edu.unicauca.security_service.validation.PatrolImageValidator;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.ObjectMapper;

@Service
public class PatrolReportService {
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final String ROUTING_KEY = "security.patrol-report.created";
    private final PatrolReportRepository repository;
    private final PatrolImageValidator images;
    private final MediaStorage media;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final ObjectMapper json;
    private final IdentityClient identity;

    @Autowired
    public PatrolReportService(PatrolReportRepository repository, PatrolImageValidator images,
            MediaStorage media, PlatformTransactionManager txManager, Clock clock, ObjectMapper json,
            IdentityClient identity) {
        this.repository = repository;
        this.images = images;
        this.media = media;
        this.transaction = new TransactionTemplate(txManager);
        this.clock = clock;
        this.json = json;
        this.identity = identity;
    }

    public PatrolReportService(PatrolReportRepository repository, PatrolImageValidator images,
            MediaStorage media, PlatformTransactionManager txManager, Clock clock, ObjectMapper json) {
        this(repository, images, media, txManager, clock, json, null);
    }

    private record Reserved(PatrolReportRepository.Reservation value, UUID occurrenceId, boolean fresh,
            PatrolReport.View replay) { }

    public PatrolReport.View create(UUID complexId, UUID guardId, CreatePatrolReportRequest request,
            MultipartFile image, String key) {
        validateRequest(request, key);
        PatrolImageValidator.Validated validated = images.validate(image);
        String hash = fingerprint(request, validated.sha256());
        Reserved reserved = transaction.execute(status -> reserve(complexId, guardId, request, key, hash));
        if (reserved.replay() != null) return withGuardName(reserved.replay());
        var reservation = reserved.value();
        MediaStorage.Asset asset = null;
        boolean finalizationAttempted = false;
        try {
            if (!reserved.fresh()) asset = media.find(reservation.publicId()).orElse(null);
            if (asset == null) {
                try {
                    asset = media.upload(validated.bytes(), reservation.publicId());
                } catch (PatrolApiException ex) {
                    asset = media.find(reservation.publicId()).orElseThrow(() -> ex);
                }
            }
            MediaStorage.Asset confirmed = asset;
            if (!transaction.execute(status -> repository.uploaded(reservation.id(), reservation.leaseToken(),
                    confirmed.assetId(), clock.instant())))
                throw new IllegalStateException("Reserva reemplazada durante upload");
            PatrolReport report = new PatrolReport(reservation.reportId(), complexId, guardId,
                    request.category() == null ? "OTHER" : request.category(), request.description(),
                    reservation.reportedAt(), request.executionId(),
                    reserved.occurrenceId(), request.checkpointId(), confirmed.assetId(), confirmed.publicId(),
                    confirmed.resourceType(), confirmed.deliveryType(), confirmed.format(), confirmed.bytes(),
                    confirmed.width(), confirmed.height());
            finalizationAttempted = true;
            transaction.executeWithoutResult(status -> finalizeReport(reservation, report));
            return withGuardName(report.view());
        } catch (RuntimeException ex) {
            if (!finalizationAttempted) {
                if (asset != null) compensate(reservation, asset);
                else transaction.executeWithoutResult(status -> repository.releaseReservation(reservation.id(),
                        reservation.leaseToken(), clock.instant()));
            }
            if (ex instanceof PatrolApiException api) throw api;
            throw new PatrolApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_UNAVAILABLE",
                    "No se pudo completar el reporte");
        }
    }

    private Reserved reserve(UUID complexId, UUID guardId, CreatePatrolReportRequest request,
            String key, String hash) {
        Instant now = clock.instant();
        UUID reportId = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        var proposed = new PatrolReportRepository.Reservation(UUID.randomUUID(), complexId, guardId,
                key, hash, reportId, "patrol-reports/" + complexId + "/" + reportId, now,
                "RESERVED", token, now.plus(10, ChronoUnit.MINUTES), null, null);
        boolean fresh = repository.insertReservation(proposed, now.plus(7, ChronoUnit.DAYS));
        var saved = repository.lockReservation(complexId, guardId, key);
        if (!saved.hash().equals(hash))
            throw new PatrolApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "Clave reutilizada con otro contenido");
        if (!fresh) {
            if ("COMPLETED".equals(saved.status())) {
                PatrolReport.View result = repository.find(complexId, saved.reportId())
                        .orElseThrow(() -> new IllegalStateException("Reporte idempotente ausente")).view();
                return new Reserved(saved, null, false, result);
            }
            if ("CLEANUP_PENDING".equals(saved.status()))
                throw new PatrolApiException(HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_UNAVAILABLE",
                        "Recuperación de imagen pendiente");
            if (saved.leaseUntil() != null && now.isBefore(saved.leaseUntil()))
                throw new PatrolApiException(HttpStatus.CONFLICT, "REPORT_IN_PROGRESS",
                        "El reporte con esta clave sigue en proceso");
            repository.renew(saved.id(), token, now.plus(10, ChronoUnit.MINUTES), now);
            saved = repository.lockReservation(complexId, guardId, key);
        }
        UUID occurrenceId = null;
        if (request.executionId() != null && fresh) {
            repository.lockGuardClaim(guardId);
            var execution = repository.lockExecution(complexId, request.executionId());
            if (!guardId.equals(execution.guardId())) throw notFound();
            if (now.isBefore(execution.startedAt()) || execution.completedAt() != null
                    || !now.isBefore(execution.deadlineAt()))
                throw new PatrolApiException(HttpStatus.CONFLICT, "EXECUTION_NOT_ACTIVE",
                        "El recorrido ya no está activo");
            occurrenceId = execution.occurrenceId();
            if (request.checkpointId() != null && !repository.snapshotContains(complexId,
                    occurrenceId, request.checkpointId())) throw notFound();
        } else if (request.executionId() != null) {
            // A valid prior reservation remains associated even if its execution has now ended.
            occurrenceId = repository.lockExecution(complexId, request.executionId()).occurrenceId();
        }
        return new Reserved(saved, occurrenceId, fresh, null);
    }

    private void finalizeReport(PatrolReportRepository.Reservation reservation, PatrolReport report) {
        repository.insertReport(report);
        UUID eventId = UUID.nameUUIDFromBytes(("patrol-report:" + report.id())
                .getBytes(StandardCharsets.UTF_8));
        Map<String, Object> event = Map.of(
                "eventId", eventId.toString(), "eventType", ROUTING_KEY,
                "occurredAt", report.reportedAt().toString(), "conjuntoId", report.complexId().toString(),
                "audience", Map.of("type", "ROLE", "role", "ADMIN"),
                "notification", Map.of("title", "Nueva novedad de vigilancia",
                        "body", "Se registró una novedad en el conjunto", "channel", "patrol",
                        "priority", "NORMAL"),
                "data", Map.of("reportId", report.id().toString(), "deepLink",
                        "urbanguard://patrol-reports/" + report.id()));
        try {
            repository.insertOutbox(eventId, report.id(), ROUTING_KEY, json.writeValueAsString(event),
                    clock.instant());
            if (!repository.completed(reservation.id(), reservation.leaseToken(),
                    json.writeValueAsString(report.view()), clock.instant(),
                    clock.instant().plus(7, ChronoUnit.DAYS)))
                throw new IllegalStateException("Reserva reemplazada antes de finalizar");
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo finalizar reporte y evento", ex);
        }
    }

    private void compensate(PatrolReportRepository.Reservation reservation, MediaStorage.Asset asset) {
        try {
            Boolean claimed = transaction.execute(status -> repository.cleanupPending(reservation.id(),
                    reservation.leaseToken(), asset.assetId(), clock.instant()));
            if (!Boolean.TRUE.equals(claimed)) return;
            media.delete(asset.publicId());
            transaction.executeWithoutResult(status -> repository.resetAfterCleanup(reservation.id(),
                    reservation.leaseToken(), clock.instant()));
        } catch (RuntimeException ignored) {
            // The reservation retains the deterministic public ID for scheduled reconciliation.
        }
    }

    public List<PatrolReport.View> mine(UUID complexId, UUID guardId, LocalDate from, LocalDate to) {
        Instant[] range = range(from, to);
        return repository.list(complexId, guardId, null, range[0], range[1]).stream()
                .map(PatrolReport::view)
                .map(this::withGuardName)
                .toList();
    }

    public List<PatrolReport.View> all(UUID complexId, UUID executionId, LocalDate from, LocalDate to) {
        Instant[] range = range(from, to);
        return repository.list(complexId, null, executionId, range[0], range[1]).stream()
                .map(PatrolReport::view)
                .map(this::withGuardName)
                .toList();
    }

    public PatrolReport.View detail(UUID complexId, UUID reportId, UUID actor, boolean admin) {
        return withGuardName(owned(complexId, reportId, actor, admin).view());
    }

    private PatrolReport.View withGuardName(PatrolReport.View view) {
        String guardName = identity == null ? null : identity.guardName(view.guardId());
        return view.withGuardName(guardName);
    }

    public PatrolReport.ImageAccess imageAccess(UUID complexId, UUID reportId, UUID actor, boolean admin) {
        PatrolReport report = owned(complexId, reportId, actor, admin);
        Instant expiresAt = clock.instant().plus(5, ChronoUnit.MINUTES);
        String url = media.temporaryAccess(new MediaStorage.Asset(report.assetId(), report.publicId(),
                report.resourceType(), report.deliveryType(), report.format(), report.bytes(),
                report.width(), report.height()), expiresAt);
        return new PatrolReport.ImageAccess(url, expiresAt);
    }

    private PatrolReport owned(UUID complexId, UUID reportId, UUID actor, boolean admin) {
        PatrolReport report = repository.find(complexId, reportId).orElseThrow(PatrolReportService::notFound);
        if (!admin && !actor.equals(report.guardId())) throw notFound();
        return report;
    }

    private Instant[] range(LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to) || ChronoUnit.DAYS.between(from, to) > 30)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Rango inválido");
        return new Instant[] { from.atStartOfDay(ZONE).toInstant(),
                to.plusDays(1).atStartOfDay(ZONE).toInstant() };
    }

    private void validateRequest(CreatePatrolReportRequest request, String key) {
        if (request == null || request.description() == null || request.description().isBlank()
                || request.description().length() > 1000)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT", "Descripción inválida");
        if (request.category() != null && !request.category().matches(
                "SECURITY|INFRASTRUCTURE|LIGHTING|CLEANING|OTHER"))
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT", "Categoría inválida");
        if (request.checkpointId() != null && request.executionId() == null)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_REPORT", "El punto requiere recorrido");
        if (key == null || key.isBlank() || key.length() > 120)
            throw new PatrolApiException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                    "Clave de idempotencia inválida");
    }

    private String fingerprint(CreatePatrolReportRequest request, String imageHash) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            byte[] description = request.description().getBytes(StandardCharsets.UTF_8);
            out.writeInt(description.length);
            out.write(description);
            out.writeUTF(request.category() == null ? "OTHER" : request.category());
            out.writeUTF(request.executionId() == null ? "" : request.executionId().toString());
            out.writeUTF(request.checkpointId() == null ? "" : request.checkpointId().toString());
            out.writeUTF(imageHash);
            out.flush();
            return PatrolImageValidator.hex(PatrolImageValidator.sha256(bytes.toByteArray()));
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static PatrolApiException notFound() {
        return new PatrolApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Recurso no encontrado");
    }
}

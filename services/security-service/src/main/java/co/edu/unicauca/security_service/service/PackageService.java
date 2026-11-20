package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.DeliverPackageRequest;
import co.edu.unicauca.security_service.dto.request.RegisterPackageRequest;
import co.edu.unicauca.security_service.dto.response.PackageView;
import co.edu.unicauca.security_service.entity.PackageDelivery;
import co.edu.unicauca.security_service.entity.PackageStatus;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PackageDeliveryRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class PackageService {
    private static final Logger log = LoggerFactory.getLogger(PackageService.class);
    private static final String ROUTING_KEY = "security.packages.registered";
    private static final String DELIVERED_ROUTING_KEY = "security.packages.delivered";

    private final PackageDeliveryRepository packages;
    private final PatrolEventOutboxJpaRepository outbox;
    private final ObjectMapper json;
    private final Clock clock;

    public PackageService(PackageDeliveryRepository packages, PatrolEventOutboxJpaRepository outbox,
            ObjectMapper json, Clock clock) {
        this.packages = packages;
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public PackageView register(UUID complexId, UUID actor, RegisterPackageRequest request) {
        PackageDelivery parcel = new PackageDelivery();
        Instant now = clock.instant();
        parcel.id = UUID.randomUUID();
        parcel.complexId = complexId;
        parcel.residentialUnitId = request.residentialUnitId();
        parcel.residentialUnitLabel = request.residentialUnitLabel();
        parcel.residentId = request.residentId();
        parcel.recipientName = request.recipientName().trim();
        parcel.sender = blankToNull(request.sender());
        parcel.description = blankToNull(request.description());
        parcel.observations = blankToNull(request.observations());
        parcel.status = PackageStatus.RECIBIDO;
        parcel.receivedBy = actor;
        parcel.receivedAt = now;
        parcel.evidenceUrl = blankToNull(request.evidenceUrl());
        parcel.createdAt = now;
        parcel.updatedAt = now;
        PackageDelivery saved = packages.save(parcel);
        enqueueArrivalNotification(saved, now);
        return view(saved);
    }

    @Transactional(readOnly = true)
    public List<PackageView> list(UUID complexId, String status) {
        List<PackageDelivery> found;
        if (status == null || status.isBlank()) {
            found = packages.findByComplexIdOrderByReceivedAtDesc(complexId);
        } else {
            try {
                found = packages.findByComplexIdAndStatusOrderByReceivedAtDesc(complexId, PackageStatus.valueOf(status.toUpperCase()));
            } catch (IllegalArgumentException exception) {
                throw new CheckpointApiException(HttpStatus.BAD_REQUEST, "Estado de paquete inválido");
            }
        }
        return found.stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public PackageView detail(UUID complexId, UUID id) {
        return packages.findByIdAndComplexId(id, complexId).map(this::view).orElseThrow(this::notFound);
    }

    @Transactional
    public PackageView deliver(UUID complexId, UUID id, UUID actor, DeliverPackageRequest request) {
        PackageDelivery parcel = packages.findLocked(id, complexId).orElseThrow(this::notFound);
        if (parcel.status != PackageStatus.RECIBIDO) {
            throw new CheckpointApiException(HttpStatus.CONFLICT, "El paquete ya fue procesado");
        }
        Instant now = clock.instant();
        parcel.status = PackageStatus.ENTREGADO;
        parcel.deliveredTo = request.deliveredTo().trim();
        parcel.deliveredBy = actor;
        parcel.deliveredAt = now;
        parcel.observations = request.observations() == null || request.observations().isBlank()
                ? parcel.observations
                : request.observations().trim();
        parcel.updatedAt = now;
        enqueueDeliveredNotification(parcel, now);
        return view(parcel);
    }

    /**
     * Encola (outbox) el evento de llegada del paquete para que
     * PatrolEventOutboxPublisher lo publique en Rabbit y notification-service
     * envie el push al residente. Sin residentId no hay audiencia valida
     * (EventContract USER exige userIds no vacio), asi que no se genera evento.
     */
    private void enqueueArrivalNotification(PackageDelivery parcel, Instant now) {
        if (parcel.residentId == null) {
            return;
        }
        try {
            StringBuilder body = new StringBuilder("Paquete para ").append(parcel.recipientName);
            if (parcel.sender != null && !parcel.sender.isBlank()) {
                body.append(" remitido por ").append(parcel.sender);
            }
            body.append(". Reclama el paquete en la porteria del conjunto.");
            Map<String, String> data = new LinkedHashMap<>();
            data.put("packageId", parcel.id.toString());
            data.put("complexId", parcel.complexId.toString());
            if (parcel.sender != null) {
                data.put("sender", parcel.sender);
            }
            if (parcel.residentialUnitLabel != null) {
                data.put("residentialUnitLabel", parcel.residentialUnitLabel);
            }
            data.put("deepLink", "urbanguard://packages?packageId=" + parcel.id);
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("eventId", parcel.id.toString());
            event.put("eventType", ROUTING_KEY);
            event.put("occurredAt", now.toString());
            event.put("conjuntoId", parcel.complexId.toString());
            event.put("audience", Map.of("type", "USER", "userIds", List.of(parcel.residentId.toString())));
            event.put("notification", Map.of(
                    "title", "Paquete recibido",
                    "body", body.toString(),
                    "channel", "packages",
                    "priority", "HIGH"));
            event.put("data", data);
            outbox.save(new PatrolEventOutboxEntity(parcel.id, ROUTING_KEY, json.writeValueAsString(event), now));
        } catch (Exception ex) {
            log.warn("No se pudo encolar notificacion de paquete packageId={}", parcel.id, ex);
        }
    }

    private void enqueueDeliveredNotification(PackageDelivery parcel, Instant now) {
        if (parcel.residentId == null) {
            return;
        }
        try {
            UUID eventId = UUID.nameUUIDFromBytes(("package-delivered:" + parcel.id)
                    .getBytes(StandardCharsets.UTF_8));
            Map<String, String> data = new LinkedHashMap<>();
            data.put("packageId", parcel.id.toString());
            data.put("complexId", parcel.complexId.toString());
            data.put("deliveredTo", parcel.deliveredTo);
            data.put("deepLink", "urbanguard://packages?packageId=" + parcel.id);
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("eventId", eventId.toString());
            event.put("eventType", DELIVERED_ROUTING_KEY);
            event.put("occurredAt", now.toString());
            event.put("conjuntoId", parcel.complexId.toString());
            event.put("audience", Map.of("type", "USER", "userIds", List.of(parcel.residentId.toString())));
            event.put("notification", Map.of(
                    "title", "Paquete entregado",
                    "body", "Tu paquete fue entregado a " + parcel.deliveredTo + " en porteria.",
                    "channel", "packages",
                    "priority", "HIGH"));
            event.put("data", data);
            outbox.save(new PatrolEventOutboxEntity(eventId, DELIVERED_ROUTING_KEY, json.writeValueAsString(event), now));
        } catch (Exception ex) {
            log.warn("No se pudo encolar notificacion de entrega de paquete packageId={}", parcel.id, ex);
        }
    }

    private PackageView view(PackageDelivery p) {
        return new PackageView(p.id, p.complexId, p.residentialUnitId, p.residentialUnitLabel, p.residentId,
                p.recipientName, p.sender, p.description, p.observations, p.status.name(), p.receivedBy, p.receivedAt,
                p.deliveredTo, p.deliveredBy, p.deliveredAt, p.evidenceUrl);
    }

    private CheckpointApiException notFound() {
        return new CheckpointApiException(HttpStatus.NOT_FOUND, "Paquete no encontrado");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.DeliverPackageRequest;
import co.edu.unicauca.security_service.dto.request.RegisterPackageRequest;
import co.edu.unicauca.security_service.dto.response.PackageView;
import co.edu.unicauca.security_service.entity.PackageDelivery;
import co.edu.unicauca.security_service.entity.PackageStatus;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.PackageDeliveryRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PackageService {
    private final PackageDeliveryRepository packages;
    private final Clock clock;

    public PackageService(PackageDeliveryRepository packages, Clock clock) {
        this.packages = packages;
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
        parcel.description = request.description().trim();
        parcel.observations = blankToNull(request.observations());
        parcel.status = PackageStatus.RECIBIDO;
        parcel.receivedBy = actor;
        parcel.receivedAt = now;
        parcel.evidenceUrl = blankToNull(request.evidenceUrl());
        parcel.createdAt = now;
        parcel.updatedAt = now;
        return view(packages.save(parcel));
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
        return view(parcel);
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

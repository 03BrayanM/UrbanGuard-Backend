package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.response.PackageMetricsResponse;
import co.edu.unicauca.security_service.entity.PackageDelivery;
import co.edu.unicauca.security_service.entity.PackageStatus;
import co.edu.unicauca.security_service.repository.PackageDeliveryRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PackageMetricsService {
    private final PackageDeliveryRepository packages;

    public PackageMetricsService(PackageDeliveryRepository packages) {
        this.packages = packages;
    }

    @Transactional(readOnly = true)
    public PackageMetricsResponse metrics(UUID complexId, Instant from, Instant to) {
        List<PackageDelivery> all = packages.findByComplexIdOrderByReceivedAtDesc(complexId);
        final Instant rangeFrom = from;
        final Instant rangeTo = to;

        List<PackageDelivery> inRange = all.stream()
                .filter(parcel -> rangeFrom == null || !parcel.receivedAt.isBefore(rangeFrom))
                .filter(parcel -> rangeTo == null || !parcel.receivedAt.isAfter(rangeTo))
                .toList();

        Map<PackageStatus, Long> counts = new EnumMap<>(PackageStatus.class);
        for (PackageStatus status : PackageStatus.values()) {
            counts.put(status, 0L);
        }
        for (PackageDelivery parcel : all) {
            counts.merge(parcel.status, 1L, Long::sum);
        }

        long receivedCount = inRange.size();
        long deliveredCount = all.stream()
                .filter(parcel -> parcel.status == PackageStatus.ENTREGADO && parcel.deliveredAt != null)
                .filter(parcel -> rangeFrom == null || !parcel.deliveredAt.isBefore(rangeFrom))
                .filter(parcel -> rangeTo == null || !parcel.deliveredAt.isAfter(rangeTo))
                .count();
        long delivered = counts.getOrDefault(PackageStatus.ENTREGADO, 0L);
        double averageHours = all.stream()
                .filter(parcel -> parcel.status == PackageStatus.ENTREGADO && parcel.deliveredAt != null)
                .filter(parcel -> rangeFrom == null || !parcel.receivedAt.isBefore(rangeFrom))
                .filter(parcel -> rangeTo == null || !parcel.receivedAt.isAfter(rangeTo))
                .mapToDouble(parcel -> ChronoUnit.MINUTES.between(parcel.receivedAt, parcel.deliveredAt) / 60.0)
                .average()
                .orElse(0.0);

        List<PackageMetricsResponse.PackageStatusMetric> byStatus = PackageStatus.values().length == 0
                ? List.of()
                : List.of(
                        new PackageMetricsResponse.PackageStatusMetric(PackageStatus.RECIBIDO.name(), counts.get(PackageStatus.RECIBIDO)),
                        new PackageMetricsResponse.PackageStatusMetric(PackageStatus.ENTREGADO.name(), delivered),
                        new PackageMetricsResponse.PackageStatusMetric(PackageStatus.DEVUELTO.name(), counts.get(PackageStatus.DEVUELTO)),
                        new PackageMetricsResponse.PackageStatusMetric(PackageStatus.CANCELADO.name(), counts.get(PackageStatus.CANCELADO)));

        return new PackageMetricsResponse(
                receivedCount,
                deliveredCount,
                counts.get(PackageStatus.RECIBIDO),
                counts.get(PackageStatus.DEVUELTO),
                counts.get(PackageStatus.CANCELADO),
                roundedHours(averageHours),
                byStatus,
                trend(all, rangeFrom, rangeTo));
    }

    private List<PackageMetricsResponse.PackageTrendMetric> trend(
            List<PackageDelivery> packages, Instant from, Instant to) {
        LocalDate endDate = to == null ? LocalDate.now(ZoneOffset.UTC) : LocalDate.ofInstant(to, ZoneOffset.UTC).minusDays(1);
        LocalDate startDate = from == null ? endDate.minusDays(6) : LocalDate.ofInstant(from, ZoneOffset.UTC);
        List<PackageMetricsResponse.PackageTrendMetric> result = new ArrayList<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            final LocalDate currentDate = date;
            long received = packages.stream()
                    .filter(parcel -> LocalDate.ofInstant(parcel.receivedAt, ZoneOffset.UTC).equals(currentDate))
                    .count();
            long delivered = packages.stream()
                    .filter(parcel -> parcel.deliveredAt != null)
                    .filter(parcel -> LocalDate.ofInstant(parcel.deliveredAt, ZoneOffset.UTC).equals(currentDate))
                    .count();
            if (received > 0 || delivered > 0) {
                result.add(new PackageMetricsResponse.PackageTrendMetric(date.toString(), received, delivered));
            }
        }
        return result;
    }

    private Double roundedHours(double hours) {
        return Math.round(hours * 10.0) / 10.0;
    }
}

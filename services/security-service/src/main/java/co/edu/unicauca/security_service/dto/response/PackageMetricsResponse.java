package co.edu.unicauca.security_service.dto.response;

import java.util.List;

public record PackageMetricsResponse(
        long receivedCount,
        long deliveredCount,
        long pendingCount,
        long returnedCount,
        long canceledCount,
        Double averageDeliveryHours,
        List<PackageStatusMetric> byStatus,
        List<PackageTrendMetric> trend) {

    public record PackageStatusMetric(String status, long count) {}

    public record PackageTrendMetric(String date, long receivedCount, long deliveredCount) {}
}

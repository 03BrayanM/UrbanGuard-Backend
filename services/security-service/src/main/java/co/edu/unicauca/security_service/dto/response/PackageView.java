package co.edu.unicauca.security_service.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PackageView(
        UUID id,
        UUID complexId,
        UUID residentialUnitId,
        String residentialUnitLabel,
        UUID residentId,
        String recipientName,
        String sender,
        String description,
        String observations,
        String status,
        UUID receivedBy,
        Instant receivedAt,
        String deliveredTo,
        UUID deliveredBy,
        Instant deliveredAt,
        String evidenceUrl
) {}

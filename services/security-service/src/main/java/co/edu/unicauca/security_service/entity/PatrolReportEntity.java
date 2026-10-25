package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "patrol_reports")
public class PatrolReportEntity {
    @Id public UUID id;
    @Column(name = "complex_id", nullable = false) public UUID complexId;
    @Column(name = "guard_id", nullable = false) public UUID guardId;
    @Column(nullable = false, length = 24) public String category;
    @Column(nullable = false, length = 1000) public String description;
    @Column(name = "reported_at", nullable = false) public Instant reportedAt;
    @Column(name = "execution_id") public UUID executionId;
    @Column(name = "occurrence_id") public UUID occurrenceId;
    @Column(name = "checkpoint_id") public UUID checkpointId;
    @Column(name = "asset_id", nullable = false, length = 255) public String assetId;
    @Column(name = "public_id", nullable = false, length = 255) public String publicId;
    @Column(name = "resource_type", nullable = false, length = 16) public String resourceType;
    @Column(name = "delivery_type", nullable = false, length = 32) public String deliveryType;
    @Column(nullable = false, length = 16) public String format;
    @Column(nullable = false) public long bytes;
    @Column(nullable = false) public int width;
    @Column(nullable = false) public int height;

    protected PatrolReportEntity() { }

    public PatrolReportEntity(PatrolReport value) {
        id = value.id(); complexId = value.complexId(); guardId = value.guardId();
        category = value.category(); description = value.description(); reportedAt = value.reportedAt();
        executionId = value.executionId(); occurrenceId = value.occurrenceId();
        checkpointId = value.checkpointId(); assetId = value.assetId(); publicId = value.publicId();
        resourceType = value.resourceType(); deliveryType = value.deliveryType(); format = value.format();
        bytes = value.bytes(); width = value.width(); height = value.height();
    }

    public PatrolReport toDomain() {
        return new PatrolReport(id, complexId, guardId, category, description, reportedAt, executionId,
                occurrenceId, checkpointId, assetId, publicId, resourceType, deliveryType,
                format, bytes, width, height);
    }
}

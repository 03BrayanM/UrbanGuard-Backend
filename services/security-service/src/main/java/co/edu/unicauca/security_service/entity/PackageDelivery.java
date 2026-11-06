package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "packages")
public class PackageDelivery {

    @Id public UUID id;
    @Column(name = "complex_id", nullable = false) public UUID complexId;
    @Column(name = "residential_unit_id") public UUID residentialUnitId;
    @Column(name = "residential_unit_label", length = 50) public String residentialUnitLabel;
    @Column(name = "resident_id") public UUID residentId;
    @Column(name = "recipient_name", nullable = false, length = 150) public String recipientName;
    @Column(length = 150) public String sender;
    @Column(nullable = false, length = 500) public String description;
    @Column(length = 500) public String observations;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) public PackageStatus status;
    @Column(name = "received_by", nullable = false) public UUID receivedBy;
    @Column(name = "received_at", nullable = false) public Instant receivedAt;
    @Column(name = "delivered_to", length = 150) public String deliveredTo;
    @Column(name = "delivered_by") public UUID deliveredBy;
    @Column(name = "delivered_at") public Instant deliveredAt;
    @Column(name = "evidence_url", length = 500) public String evidenceUrl;
    @Column(name = "created_at", nullable = false) public Instant createdAt;
    @Column(name = "updated_at", nullable = false) public Instant updatedAt;

    public PackageDelivery() {}
}

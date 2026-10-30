package co.edu.unicauca.security_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "patrol_guards_snapshot")
public class PatrolGuardSnapshot {
    @Id
    @Column(name = "guard_id")
    public UUID guardId;

    @Column(name = "complex_id")
    public UUID complexId;

    @Column(name = "first_name")
    public String firstName;

    @Column(name = "last_name")
    public String lastName;

    @Column(name = "full_name", nullable = false)
    public String fullName;

    @Column(name = "document_number")
    public String documentNumber;

    @Column
    public String email;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @Column(name = "synced_at", nullable = false)
    public Instant syncedAt;

    protected PatrolGuardSnapshot() {
    }

    public PatrolGuardSnapshot(UUID guardId, UUID complexId, String firstName, String lastName,
            String fullName, String documentNumber, String email, Instant updatedAt, Instant syncedAt) {
        this.guardId = guardId;
        this.complexId = complexId;
        this.firstName = firstName;
        this.lastName = lastName;
        this.fullName = fullName == null || fullName.isBlank() ? guardId.toString() : fullName;
        this.documentNumber = documentNumber;
        this.email = email;
        this.updatedAt = updatedAt;
        this.syncedAt = syncedAt;
    }

    public static PatrolGuardSnapshot of(UUID guardId, UUID complexId, String firstName, String lastName,
            String documentNumber, String email, Instant now) {
        String fn = firstName == null ? "" : firstName.trim();
        String ln = lastName == null ? "" : lastName.trim();
        String full = (fn + " " + ln).trim();
        if (full.isBlank()) {
            full = guardId.toString();
        }
        return new PatrolGuardSnapshot(guardId, complexId, fn.isBlank() ? null : fn, ln.isBlank() ? null : ln,
                full, documentNumber, email, now, now);
    }
}

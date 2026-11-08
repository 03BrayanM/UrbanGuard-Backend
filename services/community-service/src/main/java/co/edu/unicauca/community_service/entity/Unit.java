package co.edu.unicauca.community_service.entity;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "units", uniqueConstraints = @UniqueConstraint(
        name = "uq_units_complex_identifier", columnNames = {"complex_id", "normalized_identifier"}))
public class Unit {
    public static final int MAX_IDENTIFIER_LENGTH = 80;
    public static final String IDENTIFIER_REGEX = "^[\\p{L}\\p{N} -]+$";

    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile(IDENTIFIER_REGEX);

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "complex_id", nullable = false)
    private ResidentialComplex complex;

    @Column(nullable = false, length = 80)
    private String identifier;

    @Column(name = "normalized_identifier", nullable = false, length = 80)
    private String normalizedIdentifier;

    protected Unit() {
    }

    public Unit(ResidentialComplex complex, String identifier) {
        this.id = UUID.randomUUID();
        this.complex = Objects.requireNonNull(complex, "El conjunto es obligatorio");
        this.identifier = validIdentifier(identifier);
        this.normalizedIdentifier = this.identifier.toUpperCase(Locale.ROOT);
    }

    public void rename(String identifier) {
        String candidate = validIdentifier(identifier);
        this.identifier = candidate;
        this.normalizedIdentifier = candidate.toUpperCase(Locale.ROOT);
    }

    public static String normalizeIdentifier(String identifier) {
        return validIdentifier(identifier).toUpperCase(Locale.ROOT);
    }

    private static String validIdentifier(String identifier) {
        String candidate = Objects.requireNonNull(identifier, "La unidad es obligatoria").trim();
        if (candidate.isBlank()) {
            throw new IllegalArgumentException("La unidad es obligatoria");
        }
        if (candidate.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException(
                    "La unidad no puede exceder " + MAX_IDENTIFIER_LENGTH + " caracteres");
        }
        if (!IDENTIFIER_PATTERN.matcher(candidate).matches()) {
            throw new IllegalArgumentException("La unidad solo admite letras, números, espacios y guion");
        }
        return candidate;
    }

    public UUID getId() { return id; }
    public ResidentialComplex getComplex() { return complex; }
    public String getIdentifier() { return identifier; }
    public String getNormalizedIdentifier() { return normalizedIdentifier; }
}

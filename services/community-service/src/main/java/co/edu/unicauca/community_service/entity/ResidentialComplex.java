package co.edu.unicauca.community_service.entity;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "residential_complexes")
public class ResidentialComplex {

    @Id
    private UUID id;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(nullable = false, length = 255)
    private String address;

    @Column(nullable = false, length = 120)
    private String city;

    @Column(name = "number_of_units", nullable = false)
    private Integer numberOfUnits;

    @Column(name = "auth0_organization_id", length = 255)
    private String auth0OrganizationId;

    protected ResidentialComplex() {
    }

    public ResidentialComplex(String name, String address, String city, Integer numberOfUnits) {
        this(UUID.randomUUID(), name, address, city, numberOfUnits, null);
    }

    public ResidentialComplex(UUID id, String name, String address, String city, Integer numberOfUnits,
            String auth0OrganizationId) {
        if (numberOfUnits == null || numberOfUnits <= 0) {
            throw new IllegalArgumentException("El número de unidades debe ser positivo");
        }
        this.id = Objects.requireNonNull(id, "El id es obligatorio");
        this.name = Objects.requireNonNull(name, "El nombre es obligatorio");
        this.address = Objects.requireNonNull(address, "La dirección es obligatoria");
        this.city = Objects.requireNonNull(city, "La ciudad es obligatoria");
        this.numberOfUnits = numberOfUnits;
        this.auth0OrganizationId = auth0OrganizationId;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public String getCity() {
        return city;
    }

    public Integer getNumberOfUnits() {
        return numberOfUnits;
    }

    public void updateNumberOfUnits(Integer numberOfUnits) {
        if (numberOfUnits == null || numberOfUnits <= 0) {
            throw new IllegalArgumentException("El número de unidades debe ser positivo");
        }
        this.numberOfUnits = numberOfUnits;
    }

    public String getAuth0OrganizationId() {
        return auth0OrganizationId;
    }
}

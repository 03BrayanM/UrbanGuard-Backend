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

    protected ResidentialComplex() {
    }

    public ResidentialComplex(String name, String address, String city, Integer numberOfUnits) {
        if (numberOfUnits == null || numberOfUnits <= 0) {
            throw new IllegalArgumentException("El número de unidades debe ser positivo");
        }
        this.id = UUID.randomUUID();
        this.name = Objects.requireNonNull(name, "El nombre es obligatorio");
        this.address = Objects.requireNonNull(address, "La dirección es obligatoria");
        this.city = Objects.requireNonNull(city, "La ciudad es obligatoria");
        this.numberOfUnits = numberOfUnits;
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
}

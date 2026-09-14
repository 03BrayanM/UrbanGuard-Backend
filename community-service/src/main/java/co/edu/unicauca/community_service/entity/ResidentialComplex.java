package co.edu.unicauca.community_service.entity;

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

    protected ResidentialComplex() {
    }

    public ResidentialComplex(String name, String address, String city) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.address = address;
        this.city = city;
    }

    public UUID getId() {
        return id;
    }
}

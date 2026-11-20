package co.edu.unicauca.security_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.security_service.dto.request.RegisterPackageRequest;
import co.edu.unicauca.security_service.entity.PackageDelivery;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PackageDeliveryRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PackageServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-07T12:00:00Z");
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID GUARD = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper();
    private PackageDeliveryRepository packages;
    private PatrolEventOutboxJpaRepository outbox;
    private PackageService service;

    @BeforeEach
    void setUp() {
        packages = mock(PackageDeliveryRepository.class);
        outbox = mock(PatrolEventOutboxJpaRepository.class);
        when(packages.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service = new PackageService(packages, outbox, mapper, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void registerEnqueuesArrivalEventDirectedToTheResident() {
        UUID resident = UUID.randomUUID();
        RegisterPackageRequest request = new RegisterPackageRequest(UUID.randomUUID(), resident,
                "Torre 1 - Apto 201", "Ana Gomez", "DHL", "Paquete pequeño", null, null);

        service.register(COMPLEX, GUARD, request);

        ArgumentCaptor<PatrolEventOutboxEntity> captor = ArgumentCaptor.forClass(PatrolEventOutboxEntity.class);
        verify(outbox).save(captor.capture());
        PatrolEventOutboxEntity outboxEvent = captor.getValue();

        assertThat(outboxEvent.routingKey).isEqualTo("security.packages.registered");
        assertThat(outboxEvent.createdAt).isEqualTo(NOW);
        assertThat(outboxEvent.publishedAt).isNull();

        JsonNode payload = mapper.readTree(outboxEvent.payloadJson);
        assertThat(payload.get("eventId").asString()).isEqualTo(outboxEvent.eventId.toString());
        assertThat(payload.get("eventType").asString()).isEqualTo("security.packages.registered");
        assertThat(payload.get("occurredAt").asString()).isEqualTo(NOW.toString());
        assertThat(payload.get("conjuntoId").asString()).isEqualTo(COMPLEX.toString());
        assertThat(payload.at("/audience/type").asString()).isEqualTo("USER");
        assertThat(payload.at("/audience/userIds").get(0).asString()).isEqualTo(resident.toString());
        assertThat(payload.at("/notification/title").asString()).isEqualTo("Paquete recibido");
        assertThat(payload.at("/notification/body").asString()).contains("Ana Gomez").contains("DHL");
        assertThat(payload.at("/notification/channel").asString()).isEqualTo("packages");
        assertThat(payload.at("/notification/priority").asString()).isEqualTo("HIGH");
        assertThat(payload.at("/data/packageId").asString()).isEqualTo(outboxEvent.eventId.toString());
        assertThat(payload.at("/data/deepLink").asString())
                .isEqualTo("urbanguard://packages?packageId=" + outboxEvent.eventId);
    }

    @Test
    void registerWithoutResidentIdSkipsTheNotification() {
        RegisterPackageRequest request = new RegisterPackageRequest(UUID.randomUUID(), null,
                "Torre 1", "Cliente desconocido", null, "Paquete sin residente registrado", null, null);

        var view = service.register(COMPLEX, GUARD, request);

        assertThat(view.status()).isEqualTo("RECIBIDO");
        verifyNoInteractions(outbox);
    }

    @Test
    void registerAllowsMissingDescription() {
        RegisterPackageRequest request = new RegisterPackageRequest(
                UUID.randomUUID(), null, "Torre 1", "Ana Gomez", "DHL", null, null, null);

        var view = service.register(COMPLEX, GUARD, request);

        ArgumentCaptor<PackageDelivery> captor = ArgumentCaptor.forClass(PackageDelivery.class);
        verify(packages).save(captor.capture());
        assertThat(captor.getValue().description).isNull();
        assertThat(view.description()).isNull();
        verifyNoInteractions(outbox);
    }

    @Test
    void deliverWithoutResidentDoesNotEnqueueEvents() {
        UUID packageId = UUID.randomUUID();
        var saved = new co.edu.unicauca.security_service.entity.PackageDelivery();
        saved.id = packageId;
        saved.complexId = COMPLEX;
        saved.status = co.edu.unicauca.security_service.entity.PackageStatus.RECIBIDO;
        when(packages.findLocked(packageId, COMPLEX)).thenReturn(java.util.Optional.of(saved));

        service.deliver(COMPLEX, packageId, GUARD,
                new co.edu.unicauca.security_service.dto.request.DeliverPackageRequest(
                        "Ana Gomez", "Entregado al titular"));

        verifyNoInteractions(outbox);
    }

    @Test
    void deliverWithResidentEnqueuesHighPriorityDeliveredEvent() {
        UUID packageId = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        var saved = new co.edu.unicauca.security_service.entity.PackageDelivery();
        saved.id = packageId;
        saved.complexId = COMPLEX;
        saved.residentId = resident;
        saved.status = co.edu.unicauca.security_service.entity.PackageStatus.RECIBIDO;
        when(packages.findLocked(packageId, COMPLEX)).thenReturn(java.util.Optional.of(saved));

        service.deliver(COMPLEX, packageId, GUARD,
                new co.edu.unicauca.security_service.dto.request.DeliverPackageRequest(
                        "Carlos Ruiz", "Entregado con cédula"));

        ArgumentCaptor<PatrolEventOutboxEntity> captor = ArgumentCaptor.forClass(PatrolEventOutboxEntity.class);
        verify(outbox).save(captor.capture());
        PatrolEventOutboxEntity outboxEvent = captor.getValue();
        assertThat(outboxEvent.routingKey).isEqualTo("security.packages.delivered");

        JsonNode payload = mapper.readTree(outboxEvent.payloadJson);
        assertThat(payload.get("eventType").asString()).isEqualTo("security.packages.delivered");
        assertThat(payload.at("/audience/type").asString()).isEqualTo("USER");
        assertThat(payload.at("/audience/userIds").get(0).asString()).isEqualTo(resident.toString());
        assertThat(payload.at("/notification/title").asString()).isEqualTo("Paquete entregado");
        assertThat(payload.at("/notification/body").asString()).contains("Carlos Ruiz");
        assertThat(payload.at("/notification/channel").asString()).isEqualTo("packages");
        assertThat(payload.at("/notification/priority").asString()).isEqualTo("HIGH");
        assertThat(payload.at("/data/deepLink").asString())
                .isEqualTo("urbanguard://packages?packageId=" + packageId);
    }

    @Test
    void registerEnqueuesOneEventPerPackageUsingThePackageId() {
        UUID resident = UUID.randomUUID();
        List.of("DHL", "Servientrega").forEach(sender ->
                service.register(COMPLEX, GUARD, new RegisterPackageRequest(null, resident, "Torre 1",
                        "Ana Gomez", sender, "Paquete", null, null)));

        ArgumentCaptor<PatrolEventOutboxEntity> captor = ArgumentCaptor.forClass(PatrolEventOutboxEntity.class);
        verify(outbox, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(outboxEvent -> outboxEvent.eventId)
                .doesNotHaveDuplicates();
    }
}

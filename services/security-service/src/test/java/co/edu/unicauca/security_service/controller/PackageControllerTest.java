package co.edu.unicauca.security_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.dto.request.DeliverPackageRequest;
import co.edu.unicauca.security_service.dto.request.RegisterPackageRequest;
import co.edu.unicauca.security_service.dto.response.PackageView;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.service.PackageService;
import co.edu.unicauca.security_service.validation.PatrolImageValidator;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jwt.Jwt;

class PackageControllerTest {
    private static final UUID COMPLEX_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID UNIT_ID = UUID.randomUUID();
    private static final UUID RESIDENT_ID = UUID.randomUUID();

    private PackageService service;
    private CommunityAuthorizationClient authorization;
    private MediaStorage media;
    private PatrolImageValidator imageValidator;
    private PackageController controller;

    @BeforeEach
    void setUp() {
        service = mock(PackageService.class);
        authorization = mock(CommunityAuthorizationClient.class);
        media = mock(MediaStorage.class);
        imageValidator = mock(PatrolImageValidator.class);
        controller = new PackageController(service, authorization, media, imageValidator);
    }

    @Test
    void registersPackageWithoutImageAfterValidatingResident() throws Exception {
        RegisterPackageRequest request = request();
        PackageView expected = packageView();
        when(service.register(COMPLEX_ID, ACTOR_ID, request)).thenReturn(expected);

        var response = controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token", request, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isSameAs(expected);
        verify(authorization).requireActiveResident(COMPLEX_ID, "Bearer token", UNIT_ID, RESIDENT_ID, "Ana Pérez");
        verifyNoInteractions(media, imageValidator);
    }

    @Test
    void treatsAnEmptyImageAsNoEvidence() throws Exception {
        RegisterPackageRequest request = request();
        PackageView expected = packageView();
        when(service.register(COMPLEX_ID, ACTOR_ID, request)).thenReturn(expected);
        var emptyImage = new MockMultipartFile("image", "empty.png", "image/png", new byte[0]);

        var response = controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token", request, emptyImage);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verifyNoInteractions(media, imageValidator);
    }

    @Test
    void registersPackageWithValidatedImageAndTemporaryEvidenceUrl() throws Exception {
        RegisterPackageRequest request = request();
        var image = new MockMultipartFile("image", "parcel.png", "image/png", new byte[] {1, 2, 3});
        var validated = new PatrolImageValidator.Validated(new byte[] {4, 5}, "hash", "png", 1, 1);
        var asset = new MediaStorage.Asset("asset", "public-id", "image", "upload", "png", 2, 1, 1);
        when(imageValidator.validate(image)).thenReturn(validated);
        when(media.upload(any(byte[].class), anyString())).thenReturn(asset);
        when(media.temporaryAccess(any(), any())).thenReturn("temporary-url");
        when(service.register(any(), any(), any())).thenReturn(packageView());

        var response = controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token", request, image);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        verify(authorization).requireActiveResident(COMPLEX_ID, "Bearer token", UNIT_ID, RESIDENT_ID, "Ana Pérez");
        verify(imageValidator).validate(image);
        verify(media).upload(any(byte[].class), anyString());
    }

    @Test
    void doesNotPersistWhenRecipientValidationIsRejected() {
        doThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "No se pudo validar el destinatario"))
                .when(authorization).requireActiveResident(any(), any(), any(), any(), any());

        assertThatThrownBy(() -> controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token", request(), null))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(service, media, imageValidator);
    }

    @Test
    void rejectsAndDoesNotPersistWhenUnitOrResidentDoesNotExist() {
        doThrow(new CheckpointApiException(HttpStatus.FORBIDDEN, "No se pudo validar el destinatario"))
                .when(authorization).requireActiveResident(any(), any(), any(), any(), any());
        UUID unknownUnit = UUID.randomUUID();
        UUID unknownResident = UUID.randomUUID();

        assertThatThrownBy(() -> controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token",
                new RegisterPackageRequest(unknownUnit, RESIDENT_ID, "101", "Ana Pérez", null, null, null, null), null))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token",
                new RegisterPackageRequest(UNIT_ID, unknownResident, "101", "Ana Pérez", null, null, null, null), null))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.FORBIDDEN));

        verify(authorization).requireActiveResident(COMPLEX_ID, "Bearer token", unknownUnit, RESIDENT_ID, "Ana Pérez");
        verify(authorization).requireActiveResident(COMPLEX_ID, "Bearer token", UNIT_ID, unknownResident, "Ana Pérez");
        verifyNoInteractions(service, media, imageValidator);
    }

    @Test
    void doesNotPersistWhenCommunityIsUnavailable() {
        doThrow(new CheckpointApiException(HttpStatus.SERVICE_UNAVAILABLE, "Validación de residente no disponible"))
                .when(authorization).requireActiveResident(any(), any(), any(), any(), any());

        assertThatThrownBy(() -> controller.register(COMPLEX_ID, ACTOR_ID, "Bearer token", request(), null))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(service, media, imageValidator);
    }

    @Test
    void delegatesListDetailDeliveryAndGuardAuthorization() {
        UUID packageId = UUID.randomUUID();
        PackageView view = packageView();
        when(service.list(COMPLEX_ID, "RECIBIDO")).thenReturn(List.of(view));
        when(service.detail(COMPLEX_ID, packageId)).thenReturn(view);
        when(service.deliver(COMPLEX_ID, packageId, ACTOR_ID, new DeliverPackageRequest("Ana Pérez", null)))
                .thenReturn(view);
        when(authorization.requireGuard(COMPLEX_ID, "Bearer token")).thenReturn(ACTOR_ID);

        assertThat(controller.list(COMPLEX_ID, "RECIBIDO")).containsExactly(view);
        assertThat(controller.detail(COMPLEX_ID, packageId)).isSameAs(view);
        assertThat(controller.deliver(COMPLEX_ID, packageId, ACTOR_ID,
                new DeliverPackageRequest("Ana Pérez", null))).isSameAs(view);

        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claim("sub", "guard").build();
        controller.authorize(COMPLEX_ID, "Bearer token", jwt, servletRequest);
        assertThat(servletRequest.getAttribute("packageActor")).isEqualTo(ACTOR_ID);
    }

    @Test
    void rejectsMissingOrMismatchedBearerDuringGuardAuthorization() {
        MockHttpServletRequest servletRequest = new MockHttpServletRequest();
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claim("sub", "guard").build();

        assertThatThrownBy(() -> controller.authorize(COMPLEX_ID, "Bearer token", null, servletRequest))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> controller.authorize(COMPLEX_ID, "Bearer different", jwt, servletRequest))
                .isInstanceOfSatisfying(CheckpointApiException.class,
                        ex -> assertThat(ex.status()).isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(authorization);
    }

    private static RegisterPackageRequest request() {
        return new RegisterPackageRequest(
                UNIT_ID, RESIDENT_ID, "101", "Ana Pérez", null, null, null, null);
    }

    private static PackageView packageView() {
        return new PackageView(
                UUID.randomUUID(), COMPLEX_ID, UNIT_ID, "101", RESIDENT_ID, "Ana Pérez",
                null, null, null, "RECIBIDO", ACTOR_ID, Instant.now(), null, null, null, null);
    }
}

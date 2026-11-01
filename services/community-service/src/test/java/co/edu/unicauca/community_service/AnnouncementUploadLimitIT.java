package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import javax.imageio.ImageIO;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.client.MediaStorage;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
@ActiveProfiles("prototype")
class AnnouncementUploadLimitIT {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("AUTH0_ISSUER_URI", () -> "https://issuer.test/");
        registry.add("AUTH0_AUDIENCE", () -> "urbanguard-test");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.rabbitmq.host", () -> "localhost");
        registry.add("spring.rabbitmq.port", () -> "5672");
        registry.add("app.rabbit.exchange", () -> "urbanguard.events");
        registry.add("app.identity.base-url", () -> "http://identity.test");
        registry.add("app.join-code.hmac-secret", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        registry.add("app.visitor-invitation.zone-id", () -> "America/Bogota");
        registry.add("app.visitor-token.encryption-key", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        registry.add("app.visitor-token.encryption-key-version", () -> "1");
    }

    private static final String TOKEN = "announcement-upload-limit-token";

    @Autowired
    TestRestTemplate rest;
    @Autowired
    ResidentialComplexRepository complexes;
    @Autowired
    UnitRepository units;
    @Autowired
    MembershipRepository memberships;
    @Autowired
    JdbcTemplate jdbc;
    @MockitoBean
    JwtDecoder jwtDecoder;
    @MockitoBean
    IdentityClient identityClient;
    @MockitoBean
    MediaStorage media;

    private ResidentialComplex complex;

    @BeforeEach
    void setup() {
        jdbc.execute("DELETE FROM announcement_attachments");
        jdbc.execute("DELETE FROM announcements");
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        complex = complexes.save(new ResidentialComplex(UUID.randomUUID(), "Test", "Calle 1", "Popayan", 10, "ORG-UP"));
        units.save(new Unit(complex, "101"));
        UUID adminId = UUID.randomUUID();
        memberships.save(new Membership(adminId, complex, MembershipRole.ADMIN, "101"));
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", adminId.toString())
                .claim("https://urbanguard.com/rol", "ADMIN")
                .build());
        when(identityClient.currentUserId(TOKEN)).thenReturn(adminId);
        when(media.upload(any(byte[].class), anyString())).thenAnswer(inv -> {
            String publicId = inv.getArgument(1);
            byte[] bytes = inv.getArgument(0);
            return new MediaStorage.Asset("asset-" + publicId, publicId, "image", "authenticated",
                    "png", bytes.length, 2, 2);
        });
    }

    @Test
    void uploadOfTwoMegabytesIsAccepted() {
        byte[] pdf = pdfOfSize(2 * 1024 * 1024);

        ResponseEntity<String> response = upload(pdf, "two-mb.pdf");

        assertThat(response.getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void uploadOfSixMegabytesReturnsPayloadTooLarge() {
        byte[] pdf = pdfOfSize(6 * 1024 * 1024);

        ResponseEntity<String> response = upload(pdf, "six-mb.pdf");

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(new ObjectMapper().readTree(response.getBody()).get("message").asString())
                .isEqualTo("El archivo supera 5 MB");
    }

    @Test
    void metadataPartWithoutFilenameIsAccepted() {
        ResponseEntity<String> response = uploadInlineMetadata(null, null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void metadataPartWithoutFilenameWithPdfIsAccepted() {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};

        ResponseEntity<String> response = uploadInlineMetadata(pdf, "info.pdf", MediaType.APPLICATION_PDF);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(new ObjectMapper().readTree(response.getBody()).get("attachment").get("fileName").asString())
                .isEqualTo("info.pdf");
    }

    @Test
    void metadataPartWithoutFilenameWithImageIsAccepted() throws Exception {
        byte[] png = pngBytes();

        ResponseEntity<String> response = uploadInlineMetadata(png, "foto.png", MediaType.IMAGE_PNG);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(new ObjectMapper().readTree(response.getBody()).get("attachment").get("contentType").asString())
                .isEqualTo("image/png");
    }

    @Test
    void missingMetadataReturnsBadRequestWithClearMessage() {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};

        ResponseEntity<String> response = upload(null, pdf, "info.pdf", MediaType.APPLICATION_PDF);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(message(response)).isEqualTo("El campo metadata es obligatorio y no puede estar vacío");
    }

    @Test
    void emptyMetadataReturnsBadRequestWithClearMessage() {
        ResponseEntity<String> response = uploadInline("   ", null, null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(message(response)).isEqualTo("El campo metadata es obligatorio y no puede estar vacío");
    }

    @Test
    void metadataWithUnknownFieldReturnsBadRequest() {
        ResponseEntity<String> response = uploadInline(
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\",\"extra\":true}", null, null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(message(response)).isEqualTo("Cuerpo de la petición inválido");
    }

    @Test
    void invalidJsonReturnsBadRequest() {
        ResponseEntity<String> response = uploadInline("{not-json", null, null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(message(response)).isEqualTo("Cuerpo de la petición inválido");
    }

    @Test
    void fakeAttachmentTypeReturnsBadRequest() {
        byte[] content = "hello".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        ResponseEntity<String> response = uploadInlineMetadata(content, "x.txt", MediaType.APPLICATION_PDF);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(message(response)).isEqualTo("Formato de archivo no permitido");
    }

    private String message(ResponseEntity<String> response) {
        return new ObjectMapper().readTree(response.getBody()).get("message").asString();
    }

    private ResponseEntity<String> upload(byte[] pdf, String fileName) {
        return upload(resource("metadata.json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes()), pdf, fileName);
    }

    private ResponseEntity<String> uploadInlineMetadata(byte[] content, String fileName, MediaType contentType) {
        return uploadInline("{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}", content, fileName, contentType);
    }

    private ResponseEntity<String> uploadInline(String metadata, byte[] content, String fileName, MediaType contentType) {
        HttpHeaders metadataHeaders = new HttpHeaders();
        metadataHeaders.setContentType(MediaType.APPLICATION_JSON);
        return upload(new HttpEntity<>(metadata, metadataHeaders), content, fileName, contentType);
    }

    private ResponseEntity<String> upload(Object metadata, byte[] content, String fileName) {
        return upload(metadata, content, fileName, content == null ? null : MediaType.APPLICATION_PDF);
    }

    private ResponseEntity<String> upload(Object metadata, byte[] content, String fileName, MediaType contentType) {
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        if (metadata != null) {
            parts.add("metadata", metadata);
        }
        if (content != null) {
            HttpHeaders fileHeaders = new HttpHeaders();
            fileHeaders.setContentType(contentType);
            parts.add("attachment", new HttpEntity<>(resource(fileName, content), fileHeaders));
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(TOKEN);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return rest.exchange("/api/complexes/{complexId}/announcements", HttpMethod.POST,
                new HttpEntity<>(parts, headers), String.class, complex.getId());
    }

    private ByteArrayResource resource(String fileName, byte[] content) {
        return new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName;
            }
        };
    }

    private static byte[] pngBytes() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private byte[] pdfOfSize(int size) {
        byte[] content = new byte[size];
        content[0] = 0x25;
        content[1] = 0x50;
        content[2] = 0x44;
        content[3] = 0x46;
        content[4] = 0x31;
        content[5] = 0x2E;
        return content;
    }
}

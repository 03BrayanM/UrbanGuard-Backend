package co.edu.unicauca.community_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import javax.imageio.ImageIO;

import co.edu.unicauca.community_service.client.IdentityClient;
import co.edu.unicauca.community_service.client.MediaStorage;
import co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata;
import co.edu.unicauca.community_service.entity.Membership;
import co.edu.unicauca.community_service.entity.MembershipRole;
import co.edu.unicauca.community_service.entity.ResidentialComplex;
import co.edu.unicauca.community_service.entity.Unit;
import co.edu.unicauca.community_service.repository.AnnouncementRepository;
import co.edu.unicauca.community_service.repository.MembershipRepository;
import co.edu.unicauca.community_service.repository.ResidentialComplexRepository;
import co.edu.unicauca.community_service.repository.UnitRepository;
import co.edu.unicauca.community_service.service.AnnouncementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("prototype")
@Import(AnnouncementPostgresIT.TestConfig.class)
class AnnouncementPostgresIT {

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

    @Autowired
    MockMvc mvc;
    @Autowired
    ResidentialComplexRepository complexes;
    @Autowired
    UnitRepository units;
    @Autowired
    MembershipRepository memberships;
    @Autowired
    AnnouncementRepository announcements;
    @Autowired
    AnnouncementService announcementService;
    @Autowired
    JdbcTemplate jdbc;
    @MockitoBean
    JwtDecoder jwtDecoder;
    @MockitoBean
    IdentityClient identityClient;
    @MockitoBean
    MediaStorage media;

    private static final String TOKEN = "announcement-test-token";
    private ResidentialComplex complex;
    private UUID adminId;
    private UUID residentId;

    @org.springframework.boot.test.context.TestConfiguration
    static class TestConfig {
    }

    @BeforeEach
    void setup() {
        jdbc.execute("DELETE FROM announcement_attachments");
        jdbc.execute("DELETE FROM announcements");
        memberships.deleteAll();
        units.deleteAll();
        complexes.deleteAll();
        complex = new ResidentialComplex(UUID.randomUUID(), "Test", "Calle 1", "Popayan", 10, "ORG-IT");
        complex = complexes.save(complex);
        Unit unit = units.save(new Unit(complex, "101"));
        adminId = UUID.randomUUID();
        residentId = UUID.randomUUID();
        memberships.save(new Membership(adminId, complex, MembershipRole.ADMIN, "101"));
        memberships.save(new Membership(residentId, complex, MembershipRole.RESIDENT, "101"));
        when(identityClient.currentUserId(TOKEN)).thenAnswer(inv -> {
            org.springframework.security.core.context.SecurityContext ctx = org.springframework.security.core.context.SecurityContextHolder
                    .getContext();
            if (ctx.getAuthentication() == null) {
                return adminId;
            }
            Object principal = ctx.getAuthentication().getPrincipal();
            if (principal instanceof Jwt jwt) {
                String sub = jwt.getSubject();
                if (sub != null) {
                    try {
                        return UUID.fromString(sub);
                    } catch (Exception ex) {
                        return adminId;
                    }
                }
            }
            return adminId;
        });
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", adminId.toString())
                .claim("https://urbanguard.com/rol", "ADMIN")
                .build());
        when(media.upload(any(byte[].class), anyString())).thenAnswer(inv -> {
            String publicId = inv.getArgument(1);
            byte[] bytes = inv.getArgument(0);
            return new MediaStorage.Asset("asset-" + publicId, publicId, "image", "authenticated",
                    "png", bytes.length, 2, 2);
        });
    }

    @Test
    void createTextOnlyPersistsWithRealService() {
        var response = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Aviso", "Cuerpo"), null, TOKEN);

        assertThat(response.announcementId()).isNotNull();
        assertThat(response.attachment()).isNull();
        assertThat(announcements.findById(response.announcementId())).isPresent();
    }

    @Test
    void createWithPdfPersistsWithRealService() {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        var attachment = new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf);

        var response = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Comunicado", "Texto oficial"), attachment, TOKEN);

        assertThat(response.announcementId()).isNotNull();
        assertThat(response.attachment()).isNotNull();
        assertThat(response.attachment().fileName()).isEqualTo("info.pdf");
        assertThat(announcements.findById(response.announcementId())).isPresent();
    }

    @Test
    void postTextOnlyReturnsCreated() throws Exception {
        MockMultipartFile metadata = metadata("Aviso", "Cuerpo");

        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.announcementId").isNotEmpty())
                .andExpect(jsonPath("$.attachment").doesNotExist());
    }

    @Test
    void postPdfListsWithoutBytesAndDownloads() throws Exception {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        MockMultipartFile metadata = metadata("Comunicado", "Texto oficial");
        MockMultipartFile attachment = new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf);

        MvcResult created = mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata).file(attachment)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachment.fileName").value("info.pdf"))
                .andReturn();
        UUID announcementId = UUID.fromString(new ObjectMapper()
                .readTree(created.getResponse().getContentAsString()).get("announcementId").asString());

        mvc.perform(get("/api/complexes/{complexId}/announcements", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attachment.fileName").value("info.pdf"))
                .andExpect(jsonPath("$[0].attachment.content").doesNotExist());

        MvcResult downloaded = mvc.perform(get(
                        "/api/complexes/{complexId}/announcements/{id}/attachment", complex.getId(), announcementId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn();
        assertThat(downloaded.getResponse().getContentAsByteArray()).isEqualTo(pdf);
    }

    @Test
    void postImageReturnsCreated() throws Exception {
        byte[] png = pngBytes();
        MockMultipartFile metadata = metadata("Imagen", "Foto");
        MockMultipartFile attachment = new MockMultipartFile("attachment", "foto.png", "image/png", png);

        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata).file(attachment)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachment.contentType").value("image/png"));
    }

    @Test
    void postReturnsForbiddenForNonAdmin() throws Exception {
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", residentId.toString())
                .claim("https://urbanguard.com/rol", "RESIDENT")
                .build());
        when(identityClient.currentUserId(TOKEN)).thenReturn(residentId);

        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata("Aviso", "Cuerpo"))
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    void postReturnsBadRequestForFakeAttachmentType() throws Exception {
        MockMultipartFile attachment = new MockMultipartFile("attachment", "x.txt", "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata("Aviso", "Cuerpo")).file(attachment)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Formato de archivo no permitido"));
    }

    private MockMultipartFile metadata(String title, String body) {
        return new MockMultipartFile("metadata", "metadata.json", "application/json",
                ("{\"title\":\"" + title + "\",\"body\":\"" + body + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] pngBytes() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    void putUpdatesAnnouncementWithRealService() throws Exception {
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Original", "Cuerpo original"), null, TOKEN);

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{id}", complex.getId(), created.announcementId())
                        .file(metadata("Actualizado", "Cuerpo actualizado"))
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Actualizado"))
                .andExpect(jsonPath("$.body").value("Cuerpo actualizado"));

        var stored = announcements.findById(created.announcementId()).orElseThrow();
        assertThat(stored.getTitle()).isEqualTo("Actualizado");
        assertThat(stored.getBody()).isEqualTo("Cuerpo actualizado");
    }

    @Test
    void putKeepsExistingPdfAttachment() throws Exception {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Original", "Cuerpo original"),
                new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf), TOKEN);

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{id}", complex.getId(), created.announcementId())
                        .file(metadata("Actualizado", "Cuerpo actualizado"))
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachment.fileName").value("info.pdf"));

        var stored = announcements.findById(created.announcementId()).orElseThrow();
        assertThat(stored.getAttachment()).isNotNull();
        assertThat(stored.getAttachment().getFileName()).isEqualTo("info.pdf");
    }

    @Test
    void putReplacesExistingPdfAttachment() throws Exception {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Original", "Cuerpo original"),
                new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf), TOKEN);
        MockMultipartFile replacement = new MockMultipartFile("attachment", "nuevo.pdf",
                "application/pdf", pdf);

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{id}", complex.getId(), created.announcementId())
                        .file(metadata("Actualizado", "Cuerpo actualizado"))
                        .file(replacement)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachment.fileName").value("nuevo.pdf"));

        var stored = announcements.findById(created.announcementId()).orElseThrow();
        assertThat(stored.getAttachment()).isNotNull();
        assertThat(stored.getAttachment().getFileName()).isEqualTo("nuevo.pdf");
    }

    @Test
    void putRemovesExistingPdfAttachment() throws Exception {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Original", "Cuerpo original"),
                new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf), TOKEN);

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{id}", complex.getId(), created.announcementId())
                        .file(metadata("Actualizado", "Cuerpo actualizado"))
                        .param("removeAttachment", "true")
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachment").doesNotExist());

        var stored = announcements.findById(created.announcementId()).orElseThrow();
        assertThat(stored.getAttachment()).isNull();
    }

    @Test
    void putReturnsForbiddenForNonAdmin() throws Exception {
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("Original", "Cuerpo original"), null, TOKEN);
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", residentId.toString())
                .claim("https://urbanguard.com/rol", "RESIDENT")
                .build());
        when(identityClient.currentUserId(TOKEN)).thenReturn(residentId);

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{id}", complex.getId(), created.announcementId())
                        .file(metadata("Actualizado", "Cuerpo actualizado"))
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    void deleteRemovesAnnouncementWithRealService() throws Exception {
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("A borrar", "Cuerpo"), null, TOKEN);

        mvc.perform(delete("/api/complexes/{complexId}/announcements/{id}", complex.getId(),
                        created.announcementId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(announcements.findById(created.announcementId())).isEmpty();
    }

    @Test
    void deleteRemovesAnnouncementWithPdfAttachment() throws Exception {
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("A borrar", "Cuerpo"),
                new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf), TOKEN);

        mvc.perform(delete("/api/complexes/{complexId}/announcements/{id}", complex.getId(),
                        created.announcementId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNoContent());

        assertThat(announcements.findById(created.announcementId())).isEmpty();
        Integer remaining = jdbc.queryForObject(
                "SELECT COUNT(*) FROM announcement_attachments WHERE announcement_id = ?",
                Integer.class, created.announcementId());
        assertThat(remaining).isZero();
    }

    @Test
    void deleteReturnsForbiddenForNonAdmin() throws Exception {
        var created = announcementService.create(complex.getId(),
                new CreateAnnouncementMetadata("A borrar", "Cuerpo"), null, TOKEN);
        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", residentId.toString())
                .claim("https://urbanguard.com/rol", "RESIDENT")
                .build());
        when(identityClient.currentUserId(TOKEN)).thenReturn(residentId);

        mvc.perform(delete("/api/complexes/{complexId}/announcements/{id}", complex.getId(),
                        created.announcementId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    void createListAndDownload() throws Exception {
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Comunicado\",\"body\":\"Texto oficial\"}".getBytes(StandardCharsets.UTF_8));
        byte[] pdf = new byte[]{0x25, 0x50, 0x44, 0x46, 0x31, 0x2E};
        MockMultipartFile attachment = new MockMultipartFile("attachment", "info.pdf", "application/pdf", pdf);
        MvcResult result = mvc.perform(multipart("/api/complexes/{complexId}/announcements", complex.getId())
                        .file(metadata).file(attachment)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isCreated())
                .andReturn();
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.readTree(result.getResponse().getContentAsString());
        UUID announcementId = UUID.fromString(json.get("announcementId").asString());
        assertThat(json.get("attachment").get("fileName").asString()).isEqualTo("info.pdf");

        when(jwtDecoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN)
                .header("alg", "none")
                .claim("sub", residentId.toString())
                .claim("https://urbanguard.com/rol", "RESIDENT")
                .build());
        when(identityClient.currentUserId(TOKEN)).thenReturn(residentId);

        mvc.perform(get("/api/complexes/{complexId}/announcements", complex.getId())
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk());

        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complex.getId(), announcementId)
                        .header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk());
        assertThat(announcements.findById(announcementId)).isPresent();
    }
}

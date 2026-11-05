package co.edu.unicauca.community_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import co.edu.unicauca.community_service.dto.response.AnnouncementAttachmentResponse;
import co.edu.unicauca.community_service.dto.response.AnnouncementResponse;
import co.edu.unicauca.community_service.entity.AnnouncementAttachment;
import co.edu.unicauca.community_service.exception.ApiException;
import co.edu.unicauca.community_service.service.AnnouncementService;
import co.edu.unicauca.community_service.validation.StrictRequestParser;

@WebMvcTest(AnnouncementController.class)
class AnnouncementControllerTest {

    @Autowired
    MockMvc mvc;
    @MockitoBean
    AnnouncementService service;
    @MockitoBean
    StrictRequestParser parser;

    @TestConfiguration
    static class SecurityTestConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token)
                    .header("alg", "none")
                    .claim("sub", "test")
                    .build();
        }
    }

    private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor adminJwt() {
        return jwt().jwt(builder -> builder.claim("https://urbanguard.com/rol", "ADMIN"));
    }

    @Test
    void post201WithoutAttachment() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(parser.parse(any(String.class), eq(co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata.class)))
                .thenReturn(new co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(service.create(eq(complexId), any(), any(), any())).thenReturn(
                new AnnouncementResponse(announcementId, "Aviso", "Cuerpo", Instant.now(), null));
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes());
        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complexId).file(metadata).with(adminJwt()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.announcementId").value(announcementId.toString()))
                .andExpect(jsonPath("$.attachment").doesNotExist());
    }

    @Test
    void post401() throws Exception {
        UUID complexId = UUID.randomUUID();
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes());
        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complexId).file(metadata).with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void post403() throws Exception {
        UUID complexId = UUID.randomUUID();
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes());
        when(parser.parse(any(String.class), eq(co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata.class)))
                .thenReturn(new co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(service.create(eq(complexId), any(), any(), any())).thenThrow(new ApiException(HttpStatus.FORBIDDEN, "forbidden"));
        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complexId).file(metadata).with(adminJwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void put200UpdatesAnnouncement() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(parser.parse(any(String.class), eq(co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata.class)))
                .thenReturn(new co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(service.update(eq(complexId), eq(announcementId), any(), any(), eq(false), any())).thenReturn(
                new AnnouncementResponse(announcementId, "Aviso", "Cuerpo", Instant.now(), null));
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes());

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{announcementId}", complexId, announcementId)
                        .file(metadata).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.announcementId").value(announcementId.toString()))
                .andExpect(jsonPath("$.title").value("Aviso"));
    }

    @Test
    void put400WhenMetadataIsMissing() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{announcementId}", complexId, announcementId)
                        .with(adminJwt()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void put403WhenNotAdmin() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(parser.parse(any(String.class), eq(co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata.class)))
                .thenReturn(new co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata("Aviso", "Cuerpo"));
        when(service.update(eq(complexId), eq(announcementId), any(), any(), eq(false), any()))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "forbidden"));
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\",\"body\":\"Cuerpo\"}".getBytes());

        mvc.perform(multipart(org.springframework.http.HttpMethod.PUT,
                        "/api/complexes/{complexId}/announcements/{announcementId}", complexId, announcementId)
                        .file(metadata).with(adminJwt()))
                .andExpect(status().isForbidden());
    }

    @Test
    void delete204() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();

        mvc.perform(delete("/api/complexes/{complexId}/announcements/{announcementId}", complexId, announcementId)
                        .with(adminJwt()))
                .andExpect(status().isNoContent());
    }

    @Test
    void delete401WithoutToken() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();

        mvc.perform(delete("/api/complexes/{complexId}/announcements/{announcementId}", complexId, announcementId)
                        .with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listOk() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        when(service.list(eq(complexId), any())).thenReturn(List.of(
                new AnnouncementResponse(announcementId, "Aviso", "Cuerpo", Instant.now(), new AnnouncementAttachmentResponse("a.pdf", "application/pdf", 10))));
        mvc.perform(get("/api/complexes/{complexId}/announcements", complexId).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attachment.fileName").value("a.pdf"));
    }

    @Test
    void downloadSetsHeaders() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        AnnouncementAttachment attachment = new AnnouncementAttachment() {
            @Override
            public String getFileName() {
                return "foto.png";
            }

            @Override
            public String getContentType() {
                return "image/png";
            }

            @Override
            public byte[] getContent() {
                return new byte[]{1, 2, 3};
            }
        };
        when(service.download(eq(complexId), eq(announcementId), any())).thenReturn(attachment);
        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complexId, announcementId).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("inline")));
    }

    @Test
    void post400WhenMetadataIsMissing() throws Exception {
        UUID complexId = UUID.randomUUID();
        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complexId).with(adminJwt()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void downloadRedirectsToTemporaryAccessWhenContentIsStoredRemotely() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        when(attachment.getContent()).thenReturn(null);
        when(service.download(eq(complexId), eq(announcementId), any())).thenReturn(attachment);
        when(service.imageAccess(eq(complexId), eq(announcementId), any()))
                .thenReturn(new co.edu.unicauca.community_service.dto.response.AnnouncementImageAccess(
                        "https://cdn.example/image", Instant.now()));

        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complexId, announcementId).with(adminJwt()))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://cdn.example/image"));
    }

    @Test
    void downloadFallsBackToOctetStreamAndDefaultFileName() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        AnnouncementAttachment attachment = mock(AnnouncementAttachment.class);
        when(attachment.getContent()).thenReturn(new byte[]{1, 2, 3});
        when(attachment.getContentType()).thenReturn(null);
        when(attachment.getFileName()).thenReturn(null);
        when(service.download(eq(complexId), eq(announcementId), any())).thenReturn(attachment);

        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complexId, announcementId).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("archivo")));
    }

    @Test
    void downloadUsesAttachmentDispositionForPdfAndOtherTypes() throws Exception {
        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        AnnouncementAttachment pdf = mock(AnnouncementAttachment.class);
        when(pdf.getContent()).thenReturn(new byte[]{1});
        when(pdf.getContentType()).thenReturn("application/pdf");
        when(pdf.getFileName()).thenReturn("doc.pdf");
        when(service.download(eq(complexId), eq(announcementId), any())).thenReturn(pdf);

        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complexId, announcementId).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("name=\"attachment\"")))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename=\"doc.pdf\"")));

        AnnouncementAttachment other = mock(AnnouncementAttachment.class);
        when(other.getContent()).thenReturn(new byte[]{1});
        when(other.getContentType()).thenReturn("text/plain");
        when(other.getFileName()).thenReturn("nota.txt");
        when(service.download(eq(complexId), eq(announcementId), any())).thenReturn(other);

        mvc.perform(get("/api/complexes/{complexId}/announcements/{id}/attachment", complexId, announcementId).with(adminJwt()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/plain"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("name=\"attachment\"")));
    }

    @Test
    void post400OnBadParse() throws Exception {
        UUID complexId = UUID.randomUUID();
        MockMultipartFile metadata = new MockMultipartFile("metadata", "metadata.json", "application/json",
                "{\"title\":\"Aviso\"}".getBytes());
        when(parser.parse(any(String.class), eq(co.edu.unicauca.community_service.dto.request.CreateAnnouncementMetadata.class)))
                .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "Datos inválidos"));
        mvc.perform(multipart("/api/complexes/{complexId}/announcements", complexId).file(metadata).with(adminJwt()))
                .andExpect(status().isBadRequest());
    }
}

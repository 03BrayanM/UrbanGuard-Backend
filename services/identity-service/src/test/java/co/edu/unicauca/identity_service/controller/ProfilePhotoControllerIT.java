package co.edu.unicauca.identity_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.unicauca.identity_service.client.MediaStorage;
import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.entity.Usuario;
import co.edu.unicauca.identity_service.repository.UserRepository;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
class ProfilePhotoControllerIT {
    @Autowired MockMvc mvc;
    @Autowired UserRepository repository;
    @MockitoBean MediaStorage media;
    @MockitoBean Auth0Client auth0Client;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    @Test
    void getOwnProfileWithoutPhotoIncludesNullAndKeepsLegacyMeMinimal() throws Exception {
        var user = repository.saveAndFlush(Usuario.of("auth0|profile", "profile@example.com", "Ana", "Pérez", null));
        mvc.perform(get("/api/users/me/profile").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(user.getPublicId().toString()))
                .andExpect(jsonPath("$.name").value("Ana Pérez"))
                .andExpect(jsonPath("$.profilePhotoUrl").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.profilePhotoExpiresAt").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/users/me").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(user.getPublicId().toString()))
                .andExpect(jsonPath("$.profilePhotoUrl").doesNotExist());
    }

    @Test
    void putFirstPhotoPersistsReferenceAndReturnsSignedUrl() throws Exception {
        var user = repository.saveAndFlush(Usuario.of("auth0|profile", "profile@example.com", "Ana", null, null));
        when(media.upload(any(byte[].class), anyString())).thenAnswer(invocation ->
                new MediaStorage.Asset("asset-1", invocation.getArgument(1), "png"));
        when(media.temporaryAccess(anyString(), eq("png"), any()))
                .thenReturn("https://cloudinary.test/signed");
        mvc.perform(multipart("/api/users/me/profile-photo").file(png())
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.profilePhotoUrl").value("https://cloudinary.test/signed"))
                .andExpect(jsonPath("$.profilePhotoExpiresAt").exists());
        var saved = repository.findByPublicId(user.getPublicId()).orElseThrow();
        assertThat(saved.getProfilePhotoAssetId()).isEqualTo("asset-1");
        assertThat(saved.getProfilePhotoPublicId()).startsWith("profiles/" + user.getPublicId() + "/");
        assertThat(saved.getProfilePhotoRevision()).isEqualTo(1);
    }

    @Test
    void jwtAndValidationFailuresDoNotUpload() throws Exception {
        mvc.perform(get("/api/users/me/profile")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/users/me/profile-photo").file(png())
                .with(request -> { request.setMethod("PUT"); return request; }))
                .andExpect(status().isUnauthorized());
        repository.saveAndFlush(Usuario.of("auth0|profile", "profile@example.com", "Ana", null, null));
        mvc.perform(multipart("/api/users/me/profile-photo")
                        .file(new MockMultipartFile("image", "bad.png", "image/png", new byte[] {1, 2}))
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/users/me/profile-photo")
                        .file(new MockMultipartFile("image", new byte[0]))
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/users/me/profile-photo")
                        .file(new MockMultipartFile("image", "large.png", "image/png",
                                new byte[5 * 1024 * 1024 + 1]))
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(multipart("/api/users/me/profile-photo")
                        .file(png())
                        .file(new MockMultipartFile("extra", "x.txt", "text/plain", new byte[] {1}))
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ownProfileUsesExistingJit() throws Exception {
        mvc.perform(get("/api/users/me/profile").header("Authorization", bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.profilePhotoUrl").value(org.hamcrest.Matchers.nullValue()));
        assertThat(repository.findByAuth0Subject("auth0|profile")).isPresent();
    }

    @Test
    void inactiveUserCannotReadOrReplacePhoto() throws Exception {
        var user = Usuario.of("auth0|profile", "profile@example.com", "Ana", null, null);
        user.setActivo(false);
        repository.saveAndFlush(user);
        mvc.perform(get("/api/users/me/profile").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/users/me/profile-photo").file(png())
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .header("Authorization", bearer()))
                .andExpect(status().isForbidden());
    }

    private String bearer() {
        return "Bearer " + SecurityTestConfig.token("auth0|profile", "RESIDENT", null);
    }

    private MockMultipartFile png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 3, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return new MockMultipartFile("image", "photo.png", "image/png", bytes.toByteArray());
    }
}

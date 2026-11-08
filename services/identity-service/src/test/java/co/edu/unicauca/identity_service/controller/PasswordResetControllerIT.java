package co.edu.unicauca.identity_service.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import co.edu.unicauca.identity_service.service.PasswordResetService;
import co.edu.unicauca.identity_service.support.SecurityTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityTestConfig.class)
class PasswordResetControllerIT {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PasswordResetService passwordResetService;

    @Test
    void acceptsValidAnonymousRequestAndReturnsGenericNoStoreConfirmation() throws Exception {
        mvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("Si el correo está asociado a una cuenta")));

        verify(passwordResetService).requestPasswordReset("user@example.com");
    }

    @Test
    void rejectsMalformedEmailBeforeCallingService() throws Exception {
        mvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(passwordResetService);
    }

    @Test
    void registeredAndUnregisteredEmailsReceiveTheSameConfirmation() throws Exception {
        MvcResult registered = mvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"registered@example.com\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        MvcResult unregistered = mvc.perform(post("/api/auth/password-reset")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@example.com\"}"))
                .andExpect(status().isAccepted())
                .andReturn();

        org.assertj.core.api.Assertions.assertThat(unregistered.getResponse().getContentAsString())
                .isEqualTo(registered.getResponse().getContentAsString());
    }

    @Test
    void keepsOtherIdentityEndpointsProtected() throws Exception {
        mvc.perform(post("/api/users/me/password-change"))
                .andExpect(status().isUnauthorized());
    }
}

package co.edu.unicauca.identity_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;

import co.edu.unicauca.identity_service.client.auth0.Auth0Client;
import co.edu.unicauca.identity_service.config.Auth0Properties;
import co.edu.unicauca.identity_service.exception.Auth0Exception;
import co.edu.unicauca.identity_service.exception.InvalidAuthenticatedSubjectException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class Auth0OrganizationServiceCoverageTest {

    @Mock
    private Auth0Client auth0Client;

    private Auth0OrganizationService service;
    private Auth0Properties props;

    @BeforeEach
    void setUp() {
        props = properties("rol_admin", "rol_resident", "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);
    }

    @Test
    void addMemberRechazaArgumentosIncompletos() {
        assertThatThrownBy(() -> service.addMember("", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.addMember("org_1", ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.addMember("org_1", null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(auth0Client);
    }

    @Test
    void agregaMiembroYAsignaRolResident() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client).addOrganizationMember("org_1", "auth0|usuario");
        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void noRepiteLaInclusionSiElMiembroYaExiste() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client, never()).addOrganizationMember("org_1", "auth0|usuario");
        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void trataElConflictoDeInclusionComoOperacionIdempotente() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);
        doThrow(new Auth0Exception(HttpStatus.CONFLICT, "ya existe"))
                .when(auth0Client).addOrganizationMember("org_1", "auth0|usuario");

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void propagaUnErrorDistintoDeConflicto() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);
        Auth0Exception error = new Auth0Exception(HttpStatus.BAD_GATEWAY, "fallo");
        doThrow(error).when(auth0Client).addOrganizationMember("org_1", "auth0|usuario");

        assertThatThrownBy(() -> service.addMember("org_1", "auth0|usuario"))
                .isSameAs(error);

        verify(auth0Client, never()).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void omiteElRolSiNoEstaConfigurado() {
        props = properties("rol_admin", null, "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client, never()).assignOrganizationRole("org_1", "auth0|usuario", null);
    }

    @Test
    void omiteElRolSiEstaEnBlanco() {
        props = properties("rol_admin", "  ", "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client, never()).assignOrganizationRole("org_1", "auth0|usuario", "  ");
    }

    @Test
    void ignoraUnFalloAlAsignarElRolResident() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);
        doThrow(new IllegalStateException("rol no disponible"))
                .when(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");

        service.addMember("org_1", "auth0|usuario");

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void agregaMiembroYAsignaRolGuard() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);

        service.addMember("org_1", "auth0|usuario", "GUARD");

        verify(auth0Client).addOrganizationMember("org_1", "auth0|usuario");
        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_guard");
    }

    @Test
    void agregaMiembroYAsignaRolAdmin() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);

        service.addMember("org_1", "auth0|usuario", "ADMIN");

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_admin");
    }

    @Test
    void rechazaRolDeOrganizacionInvalido() {
        assertThatThrownBy(() -> service.addMember("org_1", "auth0|usuario", "USER"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(auth0Client);
    }

    @Test
    void omiteElRolGuardSiNoEstaConfigurado() {
        props = properties("rol_admin", "rol_resident", null);
        service = new Auth0OrganizationService(auth0Client, props);
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario", "GUARD");

        verify(auth0Client, never()).assignOrganizationRole("org_1", "auth0|usuario", null);
    }

    @Test
    void exigeUnRolConfiguradoCuandoRequireRoleEstaActivo() {
        props = properties("rol_admin", null, "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);

        assertThatThrownBy(() -> service.addMember("org_1", "auth0|usuario", "RESIDENT", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no está configurado");

        verifyNoInteractions(auth0Client);
    }

    @Test
    void exigeQueElRolNoEsteEnBlancoCuandoRequireRoleEstaActivo() {
        props = properties("rol_admin", "   ", "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);

        assertThatThrownBy(() -> service.addMember("org_1", "auth0|usuario", "RESIDENT", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no está configurado");

        verifyNoInteractions(auth0Client);
    }

    @Test
    void propagaElErrorDeAsignacionCuandoRequireRoleEstaActivo() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);
        Auth0Exception error = new Auth0Exception(HttpStatus.BAD_GATEWAY, "fallo de rol");
        doThrow(error).when(auth0Client)
                .assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");

        assertThatThrownBy(() -> service.addMember("org_1", "auth0|usuario", "RESIDENT", true))
                .isSameAs(error);
    }

    @Test
    void eliminaMiembroExistenteDeLaOrganizacion() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.removeMember("org_1", "auth0|usuario");

        verify(auth0Client).removeOrganizationMember("org_1", "auth0|usuario");
    }

    @Test
    void eliminarMiembroInexistenteEsIdempotente() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(false);

        service.removeMember("org_1", "auth0|usuario");

        verify(auth0Client, never()).removeOrganizationMember("org_1", "auth0|usuario");
    }

    @Test
    void eliminarMiembroRechazaOrganizacionOUsuarioVacios() {
        assertThatThrownBy(() -> service.removeMember("", "auth0|usuario"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.removeMember(null, "auth0|usuario"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.removeMember("org_1", " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.removeMember("org_1", null))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(auth0Client);
    }

    @Test
    void compensaSiElRolAdminNoEstaConfigurado() {
        props = properties(null, "rol_resident", "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);
        when(auth0Client.createOrganization("c_org", "Conjunto")).thenReturn("org_1");

        assertThatThrownBy(() -> service.createForUser("auth0|usuario", "c_org", "Conjunto"))
                .isInstanceOf(IllegalStateException.class);

        verify(auth0Client).deleteOrganization("org_1");
    }

    @Test
    void relanzaElErrorOriginalAunqueLaCompensacionFalle() {
        when(auth0Client.createOrganization("c_org", "Conjunto")).thenReturn("org_1");
        Auth0Exception original = new Auth0Exception(HttpStatus.BAD_GATEWAY, "original");
        doThrow(original).when(auth0Client).addOrganizationMember("org_1", "auth0|usuario");
        doThrow(new IllegalStateException("limpieza")).when(auth0Client).deleteOrganization("org_1");

        assertThatThrownBy(() -> service.createForUser("auth0|usuario", "c_org", "Conjunto"))
                .isSameAs(original);
    }

    @Test
    void relanzaElErrorDeCreacionSiNoSeEncuentraLaOrganizacion() {
        Auth0Exception original = new Auth0Exception(HttpStatus.CONFLICT, "duplicada");
        when(auth0Client.createOrganization("c_org", "Conjunto")).thenThrow(original);
        when(auth0Client.findOrganizationIdByName("c_org")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createForUser("auth0|usuario", "c_org", "Conjunto"))
                .isSameAs(original);
    }

    @Test
    void rechazaSubjectNuloAntesDeCrear() {
        assertThatThrownBy(() -> service.createForUser(null, "c_org", "Conjunto"))
                .isInstanceOf(InvalidAuthenticatedSubjectException.class);

        verifyNoInteractions(auth0Client);
    }

    @Test
    void rechazaOrganizacionNula() {
        assertThatThrownBy(() -> service.addMember(null, "auth0|usuario"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(auth0Client);
    }

    @Test
    void normalizaElRolNuloAResident() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario", null);

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void normalizaElRolEnBlancoAResident() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario", "   ");

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_resident");
    }

    @Test
    void recortaYMayusculizaElRolIndicado() {
        when(auth0Client.isOrganizationMember("org_1", "auth0|usuario")).thenReturn(true);

        service.addMember("org_1", "auth0|usuario", "  guard  ");

        verify(auth0Client).assignOrganizationRole("org_1", "auth0|usuario", "rol_guard");
    }

    @Test
    void compensaSiElRolAdminEstaEnBlanco() {
        props = properties("  ", "rol_resident", "rol_guard");
        service = new Auth0OrganizationService(auth0Client, props);
        when(auth0Client.createOrganization("c_org", "Conjunto")).thenReturn("org_1");

        assertThatThrownBy(() -> service.createForUser("auth0|usuario", "c_org", "Conjunto"))
                .isInstanceOf(IllegalStateException.class);

        verify(auth0Client).deleteOrganization("org_1");
    }

    @Test
    void sanitizaSaltosDeLineaParaLogSinMutarValoresDeNegocio() {
        String orgMaliciosa = "org_1\nINFO forjado";
        String subjectMalicioso = "auth0|usuario\r\nWARN forjado";
        when(auth0Client.isOrganizationMember(orgMaliciosa, subjectMalicioso)).thenReturn(true);

        service.addMember(orgMaliciosa, subjectMalicioso, "GUARD");

        verify(auth0Client).assignOrganizationRole(orgMaliciosa, subjectMalicioso, "rol_guard");
        assertThat(Auth0OrganizationService.sanitizeForLog(orgMaliciosa)).doesNotContain("\n", "\r");
        assertThat(Auth0OrganizationService.sanitizeForLog(subjectMalicioso)).doesNotContain("\n", "\r");
        assertThat(Auth0OrganizationService.sanitizeForLog("a\tb")).isEqualTo("a_b");
        assertThat(Auth0OrganizationService.sanitizeForLog((String) null)).isEqualTo("null");
    }

    private static Auth0Properties properties(String admin, String resident, String guard) {
        return new Auth0Properties("test.domain", "client", "secret", "aud", "conn",
                Duration.ofSeconds(3), admin, resident, guard, null, null, Duration.ofSeconds(300), "reset-client");
    }
}

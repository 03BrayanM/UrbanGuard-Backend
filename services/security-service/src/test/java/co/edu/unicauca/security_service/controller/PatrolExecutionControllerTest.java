package co.edu.unicauca.security_service.controller;

import co.edu.unicauca.security_service.client.CommunityAuthorizationClient;
import co.edu.unicauca.security_service.dto.response.PatrolExecutionView;
import co.edu.unicauca.security_service.service.PatrolExecutionStore;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PatrolExecutionControllerTest {
    @Test
    void returnsTheAuthenticatedGuardsExecutionHistory() {
        PatrolExecutionStore store = mock(PatrolExecutionStore.class);
        UUID complexId = UUID.randomUUID();
        UUID guardId = UUID.randomUUID();
        List<PatrolExecutionView> history = List.of();
        when(store.mine(complexId, guardId)).thenReturn(history);

        var result = new PatrolExecutionController(mock(CommunityAuthorizationClient.class), store)
                .mine(complexId, guardId);

        assertThat(result).isSameAs(history);
    }
}

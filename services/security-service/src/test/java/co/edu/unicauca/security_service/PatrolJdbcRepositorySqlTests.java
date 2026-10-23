package co.edu.unicauca.security_service;

import co.edu.unicauca.security_service.repository.PatrolJdbcRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PatrolJdbcRepositorySqlTests {
    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        private String sql;
        private Object[] arguments;

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            this.sql = sql;
            this.arguments = args;
            return List.of();
        }
    }

    @Test void occurrenceAndExecutionUseStaticTenantScopedQueriesWithOnlyRequestedLocks() {
        var jdbc = new RecordingJdbcTemplate();
        var repository = new PatrolJdbcRepository(jdbc);
        UUID complexId = UUID.randomUUID();
        UUID id = UUID.randomUUID();

        assertThat(repository.occurrence(complexId, id, false)).isEmpty();
        assertThat(jdbc.sql).isEqualTo("SELECT * FROM patrol_occurrences WHERE complex_id=? AND id=?");
        assertThat(jdbc.arguments).containsExactly(complexId, id);

        assertThat(repository.occurrence(complexId, id, true)).isEmpty();
        assertThat(jdbc.sql).isEqualTo("SELECT * FROM patrol_occurrences WHERE complex_id=? AND id=? FOR UPDATE");
        assertThat(jdbc.arguments).containsExactly(complexId, id);

        assertThat(repository.execution(complexId, id, false)).isEmpty();
        assertThat(jdbc.sql).isEqualTo("SELECT * FROM patrol_executions WHERE complex_id=? AND id=?");
        assertThat(jdbc.arguments).containsExactly(complexId, id);

        assertThat(repository.execution(complexId, id, true)).isEmpty();
        assertThat(jdbc.sql).isEqualTo("SELECT * FROM patrol_executions WHERE complex_id=? AND id=? FOR UPDATE");
        assertThat(jdbc.arguments).containsExactly(complexId, id);
    }
}

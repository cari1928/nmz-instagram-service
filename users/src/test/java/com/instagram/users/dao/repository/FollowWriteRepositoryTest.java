package com.instagram.users.dao.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

class FollowWriteRepositoryTest {

    private final List<String> statements = new ArrayList<>();
    private final JdbcClient jdbc = mock(JdbcClient.class);
    private final FollowWriteRepository repository = new FollowWriteRepository(jdbc);
    private final UUID id = UUID.randomUUID();

    FollowWriteRepositoryTest() {
        StatementSpec spec = mock(StatementSpec.class, RETURNS_SELF);
        when(spec.update()).thenReturn(1);
        when(jdbc.sql(anyString())).thenAnswer(invocation -> {
            statements.add(invocation.getArgument(0));
            return spec;
        });
    }

    @Test
    void decrementsAreFlooredAtZero() {
        repository.decrementFollowerCount(id);
        repository.decrementFollowingCount(id);

        assertThat(statements).hasSize(2).allSatisfy(sql -> assertThat(sql).contains("GREATEST(").contains(", 0)"));
    }

    @Test
    void incrementsAreAtomicUpdatesWithoutAReadFirst() {
        repository.incrementFollowerCount(id);
        repository.incrementFollowingCount(id);

        assertThat(statements).hasSize(2).allSatisfy(sql -> assertThat(sql).startsWith("UPDATE users SET")
                .containsPattern("(\\w+) = \\1 \\+ 1"));
    }

    @Test
    void insertIsIdempotentAndDeleteReturnsRowCount() {
        assertThat(repository.insertIfAbsent(id, id)).isEqualTo(1);
        assertThat(repository.deleteIfPresent(id, id)).isEqualTo(1);

        assertThat(statements.get(0)).contains("ON CONFLICT DO NOTHING");
        assertThat(statements.get(1)).startsWith("DELETE FROM follows");
    }
}

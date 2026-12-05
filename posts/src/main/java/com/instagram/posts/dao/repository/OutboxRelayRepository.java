package com.instagram.posts.dao.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.instagram.posts.dto.PendingEvent;

/** Native queries of the outbox relay; the partial index {@code idx_outbox_unpublished} serves the batch query. */
@Repository
public class OutboxRelayRepository {

    private final JdbcClient jdbc;

    public OutboxRelayRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Locks the oldest unpublished rows with {@code FOR UPDATE SKIP LOCKED}, so concurrent relays never take the same
     * row. Must run inside a transaction: the locks last until it ends.
     *
     * @param limit maximum number of rows
     * @return the locked rows, oldest first
     */
    public List<PendingEvent> lockBatch(int limit) {
        return jdbc.sql("""
                SELECT id, type, payload::text AS payload FROM outbox_events
                WHERE published = false ORDER BY created_at, id LIMIT :limit FOR UPDATE SKIP LOCKED""")
                .param("limit", limit)
                .query((rs, n) -> new PendingEvent(rs.getObject("id", UUID.class), rs.getString("type"),
                        rs.getString("payload")))
                .list();
    }

    /**
     * Marks rows as published.
     *
     * @param ids ids of the acknowledged rows; nothing happens when empty
     */
    public void markPublished(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE outbox_events SET published = true WHERE id IN (:ids)").param("ids", ids).update();
    }
}

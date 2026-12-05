package com.instagram.users.dao.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.stereotype.Repository;

import com.instagram.common.utilities.PageCursor;

/** Read side of the follow graph: keyset-paginated lists and follower id pages, in plain SQL. */
@Repository
public class FollowQueryRepository {

    // created_at has microsecond precision; the cursor carries milliseconds, so both sort and compare on ms
    private static final String FOLLOWED_AT_MS = "floor(extract(epoch from f.created_at) * 1000)::bigint";

    private final JdbcClient jdbc;

    public FollowQueryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Lists the followers of a user, newest follow first.
     *
     * @param userId the followed user
     * @param after the cursor position to continue after, or null for the first page
     * @param limit maximum number of rows (callers pass the page size plus one)
     * @return the follower rows
     */
    public List<FollowListRow> findFollowers(UUID userId, PageCursor after, int limit) {
        return page("f.follower_id", "f.followee_id", userId, after, limit);
    }

    /**
     * Lists the users a user follows, newest follow first.
     *
     * @param userId the following user
     * @param after the cursor position to continue after, or null for the first page
     * @param limit maximum number of rows (callers pass the page size plus one)
     * @return the followed-user rows
     */
    public List<FollowListRow> findFollowing(UUID userId, PageCursor after, int limit) {
        return page("f.followee_id", "f.follower_id", userId, after, limit);
    }

    /**
     * Pages follower ids in ascending id order (used by fan-out).
     *
     * @param followeeId the followed user
     * @param afterFollowerId last id of the previous page, or null for the first page
     * @param limit maximum number of ids
     * @return follower ids greater than {@code afterFollowerId}
     */
    public List<UUID> findFollowerIds(UUID followeeId, UUID afterFollowerId, int limit) {
        String sql = "SELECT follower_id FROM follows WHERE followee_id = :followee"
                + (afterFollowerId != null ? " AND follower_id > :after" : "")
                + " ORDER BY follower_id ASC LIMIT :limit";
        StatementSpec statement = jdbc.sql(sql).param("followee", followeeId).param("limit", limit);
        if (afterFollowerId != null) {
            statement = statement.param("after", afterFollowerId);
        }
        return statement.query((rs, row) -> rs.getObject("follower_id", UUID.class)).list();
    }

    private List<FollowListRow> page(String listedColumn, String ownerColumn, UUID userId, PageCursor after,
            int limit) {
        // the column names are constants chosen by the two public methods above, never user input
        String sql = "SELECT u.id, u.username, " + FOLLOWED_AT_MS + " AS followed_ms "
                + "FROM follows f JOIN users u ON u.id = " + listedColumn + " "
                + "WHERE " + ownerColumn + " = :user "
                + (after != null ? "AND (" + FOLLOWED_AT_MS + ", u.id) < (:ms, :cursorId) " : "")
                + "ORDER BY followed_ms DESC, u.id DESC LIMIT :limit";
        StatementSpec statement = jdbc.sql(sql).param("user", userId).param("limit", limit);
        if (after != null) {
            statement = statement.param("ms", after.epochMs()).param("cursorId", after.id());
        }
        return statement.query((rs, row) -> new FollowListRow(rs.getObject("id", UUID.class),
                rs.getString("username"), rs.getLong("followed_ms"))).list();
    }
}

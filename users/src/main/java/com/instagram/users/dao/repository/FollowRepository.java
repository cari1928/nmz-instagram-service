package com.instagram.users.dao.repository;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.instagram.users.dao.entity.Follow;
import com.instagram.users.dao.entity.FollowId;

/** Data access for {@link Follow}; {@code existsById(new FollowId(follower, followee))} answers "does A follow B". */
public interface FollowRepository extends JpaRepository<Follow, FollowId> {

    /**
     * Picks the users among the candidates that the follower follows, in one query.
     *
     * @param followerId the follower
     * @param candidateIds users to check
     * @return the candidates the follower follows
     */
    @Query("select f.id.followeeId from Follow f where f.id.followerId = :followerId and f.id.followeeId in :candidateIds")
    Set<UUID> findFollowedAmong(@Param("followerId") UUID followerId, @Param("candidateIds") Collection<UUID> candidateIds);
}

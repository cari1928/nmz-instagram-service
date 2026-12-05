package com.instagram.users.dao.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Composite key of {@link Follow}.
 *
 * @param followerId the user who follows
 * @param followeeId the user being followed
 */
@Embeddable
public record FollowId(
        @Column(name = "follower_id") UUID followerId,
        @Column(name = "followee_id") UUID followeeId) {
}

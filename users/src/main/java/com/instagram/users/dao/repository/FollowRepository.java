package com.instagram.users.dao.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.instagram.users.dao.entity.Follow;
import com.instagram.users.dao.entity.FollowId;

/** Data access for {@link Follow}; {@code existsById(new FollowId(follower, followee))} answers "does A follow B". */
public interface FollowRepository extends JpaRepository<Follow, FollowId> {
}

package com.instagram.posts.dao.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.instagram.posts.dao.entity.OutboxEvent;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
}

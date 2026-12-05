package com.instagram.posts.dao.entity;

/** Lifecycle of a post. {@code PROCESSING} is only used by the large-scale plan. */
public enum PostStatus {
    PROCESSING, PUBLISHED, DELETED
}

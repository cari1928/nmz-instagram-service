package com.instagram.media.dao.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.instagram.media.dao.entity.Media;

public interface MediaRepository extends JpaRepository<Media, UUID> {

    /**
     * Finds a media row only if it belongs to the given owner.
     *
     * @param id the media id
     * @param ownerId the expected owner
     * @return the row, or empty if it does not exist or belongs to someone else
     */
    Optional<Media> findByIdAndOwnerId(UUID id, UUID ownerId);
}

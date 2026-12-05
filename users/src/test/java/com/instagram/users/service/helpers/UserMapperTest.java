package com.instagram.users.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.users.dao.entity.User;
import com.instagram.users.dto.PublicProfile;

class UserMapperTest {

    private final UserMapper mapper = new UserMapper();
    private final User user = new User(UUID.randomUUID(), "ann", "ann@example.com", "hash");

    @Test
    void avatarUrlIsAlwaysNull() {
        assertThat(mapper.toMe(user).avatarUrl()).isNull();
        assertThat(mapper.toPublic(user).avatarUrl()).isNull();
    }

    @Test
    void meIncludesEmailAndPublicDoesNot() {
        assertThat(mapper.toMe(user).email()).isEqualTo("ann@example.com");
        assertThat(PublicProfile.class.getRecordComponents()).noneMatch(c -> c.getName().equals("email"));
    }

    @Test
    void responseCarriesTheViewerFlag() {
        PublicProfile profile = mapper.toPublic(user);

        assertThat(mapper.toResponse(profile, true).isFollowedByMe()).isTrue();
        assertThat(mapper.toResponse(profile, false).isFollowedByMe()).isFalse();
    }
}

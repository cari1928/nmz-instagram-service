package com.instagram.users.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import com.instagram.common.exception.NotFoundException;
import com.instagram.users.dao.entity.FollowId;
import com.instagram.users.dao.entity.User;
import com.instagram.users.dao.repository.FollowRepository;
import com.instagram.users.dao.repository.UserRepository;
import com.instagram.users.dto.AuthorSummary;
import com.instagram.users.dto.PublicProfile;
import com.instagram.users.dto.UpdateProfileRequest;
import com.instagram.users.dto.UserMeResponse;
import com.instagram.users.dto.UserProfileResponse;
import com.instagram.users.service.helpers.UserMapper;
import com.instagram.users.service.helpers.UserProfileCache;

class UserServiceImplTest {

    private final UserRepository users = mock(UserRepository.class);
    private final FollowRepository follows = mock(FollowRepository.class);
    private final UserProfileCache cache = mock(UserProfileCache.class);
    private final UserServiceImpl service = new UserServiceImpl(users, follows, cache, new UserMapper());

    private final UUID viewerId = UUID.randomUUID();
    private final UUID bobId = UUID.randomUUID();

    @Test
    void getMeReturnsOwnDataIncludingEmail() {
        User ann = user(viewerId, "ann", "ann@example.com");
        when(users.findById(viewerId)).thenReturn(Optional.of(ann));

        UserMeResponse me = service.getMe(viewerId);

        assertThat(me.email()).isEqualTo("ann@example.com");
        assertThat(me.username()).isEqualTo("ann");
        assertThat(me.avatarUrl()).isNull();
    }

    @Test
    void getMeForUnknownCallerIsNotFound() {
        when(users.findById(viewerId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMe(viewerId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void getProfileCacheHitDoesNotTouchTheRepository() {
        when(cache.get(bobId)).thenReturn(Optional.of(new PublicProfile(bobId, "bob", "Bob", null, null, 1, 2)));

        UserProfileResponse profile = service.getProfile(viewerId, bobId);

        assertThat(profile.username()).isEqualTo("bob");
        verifyNoInteractions(users);
        verify(cache, never()).put(any());
    }

    @Test
    void getProfileCacheMissReadsTheRepositoryAndFillsTheCache() {
        when(cache.get(bobId)).thenReturn(Optional.empty());
        when(users.findById(bobId)).thenReturn(Optional.of(user(bobId, "bob", "bob@example.com")));

        UserProfileResponse profile = service.getProfile(viewerId, bobId);

        assertThat(profile.username()).isEqualTo("bob");
        verify(cache).put(any(PublicProfile.class));
    }

    @Test
    void getProfileOfUnknownUserIsNotFound() {
        when(cache.get(bobId)).thenReturn(Optional.empty());
        when(users.findById(bobId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getProfile(viewerId, bobId)).isInstanceOf(NotFoundException.class);
        verify(cache, never()).put(any());
    }

    @Test
    void isFollowedByMeComesFromTheFollowRepository() {
        when(cache.get(bobId)).thenReturn(Optional.of(new PublicProfile(bobId, "bob", null, null, null, 0, 0)));
        when(follows.existsById(new FollowId(viewerId, bobId))).thenReturn(true);
        UUID eveId = UUID.randomUUID();
        when(cache.get(eveId)).thenReturn(Optional.of(new PublicProfile(eveId, "eve", null, null, null, 0, 0)));
        when(follows.existsById(new FollowId(viewerId, eveId))).thenReturn(false);

        assertThat(service.getProfile(viewerId, bobId).isFollowedByMe()).isTrue();
        assertThat(service.getProfile(viewerId, eveId).isFollowedByMe()).isFalse();
    }

    @Test
    void publicProfileResponseHasNoEmailField() {
        assertThat(UserProfileResponse.class.getRecordComponents())
                .noneMatch(component -> component.getName().equals("email"));
    }

    @Test
    void getProfileStillWorksWhenTheCacheIsDown() {
        // the cache helper swallows Redis errors: a failing Redis looks like a miss and writes do nothing
        when(cache.get(bobId)).thenReturn(Optional.empty());
        when(users.findById(bobId)).thenReturn(Optional.of(user(bobId, "bob", "bob@example.com")));

        assertThat(service.getProfile(viewerId, bobId).username()).isEqualTo("bob");
    }

    @Test
    void updateMeChangesOnlyTheFieldsSent() {
        User ann = user(viewerId, "ann", "ann@example.com");
        ann.setFullName("Ann");
        ann.setBio("old bio");
        when(users.findById(viewerId)).thenReturn(Optional.of(ann));
        when(users.save(ann)).thenReturn(ann);

        UserMeResponse response = service.updateMe(viewerId, new UpdateProfileRequest(null, "hello"));

        assertThat(response.fullName()).isEqualTo("Ann");
        assertThat(response.bio()).isEqualTo("hello");
    }

    @Test
    void updateMeWithEmptyStringClearsTheField() {
        User ann = user(viewerId, "ann", "ann@example.com");
        ann.setBio("old bio");
        when(users.findById(viewerId)).thenReturn(Optional.of(ann));
        when(users.save(ann)).thenReturn(ann);

        UserMeResponse response = service.updateMe(viewerId, new UpdateProfileRequest(null, ""));

        assertThat(response.bio()).isNull();
    }

    @Test
    void updateMeEvictsTheCacheAfterSaving() {
        User ann = user(viewerId, "ann", "ann@example.com");
        when(users.findById(viewerId)).thenReturn(Optional.of(ann));
        when(users.save(ann)).thenReturn(ann);

        service.updateMe(viewerId, new UpdateProfileRequest("Ann Lee", null));

        InOrder order = inOrder(users, cache);
        order.verify(users).save(ann);
        order.verify(cache).evict(viewerId);
    }

    @Test
    void updateMeForUnknownCallerIsNotFound() {
        when(users.findById(viewerId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateMe(viewerId, new UpdateProfileRequest("x", null)))
                .isInstanceOf(NotFoundException.class);
        verify(cache, never()).evict(any());
    }

    @Test
    void findAuthorReadsTheCacheThenFallsBackToTheDatabase() {
        PublicProfile cached = new PublicProfile(bobId, "bob", null, null, null, 0, 0);
        when(cache.get(bobId)).thenReturn(Optional.of(cached));
        assertThat(service.findAuthor(bobId)).isEqualTo(new AuthorSummary(bobId, "bob", null));
        verifyNoInteractions(users);

        UUID annId = UUID.randomUUID();
        when(cache.get(annId)).thenReturn(Optional.empty());
        when(users.findById(annId)).thenReturn(Optional.of(user(annId, "ann", "ann@example.com")));
        assertThat(service.findAuthor(annId).username()).isEqualTo("ann");
        verify(cache).put(any());
    }

    @Test
    void findAuthorOfAnUnknownUserIsNotFound() {
        when(cache.get(bobId)).thenReturn(Optional.empty());
        when(users.findById(bobId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findAuthor(bobId)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void findAuthorsQueriesTheDatabaseOnlyForCacheMisses() {
        UUID annId = UUID.randomUUID();
        when(cache.get(bobId)).thenReturn(Optional.of(new PublicProfile(bobId, "bob", null, null, null, 0, 0)));
        when(cache.get(annId)).thenReturn(Optional.empty());
        when(users.findAllById(List.of(annId))).thenReturn(List.of(user(annId, "ann", "ann@example.com")));

        Map<UUID, AuthorSummary> authors = service.findAuthors(List.of(bobId, annId));

        assertThat(authors).containsOnlyKeys(bobId, annId);
        assertThat(authors.get(annId).username()).isEqualTo("ann");
        verify(users).findAllById(List.of(annId));
    }

    private static User user(UUID id, String username, String email) {
        return new User(id, username, email, "hash");
    }
}

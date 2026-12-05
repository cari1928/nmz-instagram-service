package com.instagram.it;

import java.util.List;
import java.util.UUID;

/** The dev seed from ticket-0-3: six users with fixed ids and one shared password. */
public final class SeedUsers {

    public static final String PASSWORD = "password123";

    public static final SeedUser ANN = user("ann", 1, 4, 1);
    public static final SeedUser BOB = user("bob", 2, 1, 2);
    public static final SeedUser CARA = user("cara", 3, 1, 1);
    public static final SeedUser DAN = user("dan", 4, 0, 1);
    public static final SeedUser EVE = user("eve", 5, 0, 0);
    public static final SeedUser FINN = user("finn", 6, 0, 1);

    public static final List<SeedUser> ALL = List.of(ANN, BOB, CARA, DAN, EVE, FINN);

    /** Seed follows as (follower, followee) pairs. */
    public static final List<SeedFollow> FOLLOWS = List.of(
            new SeedFollow(BOB, ANN),
            new SeedFollow(CARA, ANN),
            new SeedFollow(DAN, ANN),
            new SeedFollow(FINN, ANN),
            new SeedFollow(ANN, BOB),
            new SeedFollow(BOB, CARA));

    private SeedUsers() {
    }

    private static SeedUser user(String username, int n, int followers, int following) {
        UUID id = UUID.fromString("00000000-0000-4000-8000-%012d".formatted(n));
        String fullName = Character.toUpperCase(username.charAt(0)) + username.substring(1);
        return new SeedUser(id, username, fullName, followers, following);
    }

    /**
     * A seed user.
     *
     * @param id fixed UUID
     * @param username login name
     * @param fullName display name
     * @param followerCount seeded follower counter
     * @param followingCount seeded following counter
     */
    public record SeedUser(UUID id, String username, String fullName, int followerCount, int followingCount) {

        /**
         * Returns the seed email, which follows the pattern {@code <username>@example.com}.
         *
         * @return the user's email
         */
        public String email() {
            return username + "@example.com";
        }
    }

    /**
     * A seed follow edge.
     *
     * @param follower the user who follows
     * @param followee the user being followed
     */
    public record SeedFollow(SeedUser follower, SeedUser followee) {
    }
}

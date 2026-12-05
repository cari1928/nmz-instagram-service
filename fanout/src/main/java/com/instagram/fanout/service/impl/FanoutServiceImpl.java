package com.instagram.fanout.service.impl;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.instagram.fanout.dto.PostPublishedEvent;
import com.instagram.fanout.service.FanoutService;
import com.instagram.fanout.service.helpers.FanoutProperties;
import com.instagram.fanout.service.helpers.FeedStore;
import com.instagram.users.service.FollowerLookup;

@Service
public class FanoutServiceImpl implements FanoutService {

    private final FollowerLookup followers;
    private final FeedStore feeds;
    private final FanoutProperties properties;

    public FanoutServiceImpl(FollowerLookup followers, FeedStore feeds, FanoutProperties properties) {
        this.followers = followers;
        this.feeds = feeds;
        this.properties = properties;
    }

    @Override
    public void fanOut(PostPublishedEvent event) {
        long score = event.createdAt().toEpochMilli();
        int max = properties.feedMaxSize();
        feeds.addAndTrim(List.of(event.authorId()), event.postId(), score, max);

        UUID after = null;
        List<UUID> page;
        do {
            page = followers.findFollowerIds(event.authorId(), after, FollowerLookup.MAX_LIMIT);
            feeds.addAndTrim(page, event.postId(), score, max);
            if (!page.isEmpty()) {
                after = page.get(page.size() - 1);
            }
        } while (page.size() >= FollowerLookup.MAX_LIMIT);
    }
}

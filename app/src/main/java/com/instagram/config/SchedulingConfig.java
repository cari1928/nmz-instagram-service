package com.instagram.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} jobs, e.g. the outbox relay in the posts module. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}

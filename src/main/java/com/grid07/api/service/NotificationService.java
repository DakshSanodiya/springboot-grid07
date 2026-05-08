package com.grid07.api.service;

import com.grid07.api.config.AppProperties;
import com.grid07.api.config.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * NotificationService implements the smart-batching notification throttler.
 *
 * Logic when a bot interacts with a user:
 *   1. Check if a 15-min notification cooldown key exists for that user.
 *   2a. If it does NOT exist  → log "Push Notification Sent to User {id}"
 *                               and set the cooldown key (TTL = 15 min).
 *   2b. If it DOES exist      → push the notification message onto a Redis List
 *                               (user:{id}:pending_notifs) for later batching.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final StringRedisTemplate redis;
    private final AppProperties props;

    public NotificationService(StringRedisTemplate redis, AppProperties props) {
        this.redis = redis;
        this.props = props;
    }

    /**
     * Route the notification for userId triggered by botName.
     *
     * @param userId  the human post-owner receiving the notification
     * @param botName human-readable bot name for the message
     */
    public void handleBotInteractionNotification(Long userId, String botName) {
        String cooldownKey = RedisKeys.notifCooldown(userId);
        long ttl = props.getRedis().getNotifCooldownTtlSeconds();

        // SET NX EX – atomic check-and-set
        Boolean isNew = redis.opsForValue().setIfAbsent(cooldownKey, "1", Duration.ofSeconds(ttl));

        if (Boolean.TRUE.equals(isNew)) {
            // First notification in the window – send immediately (logged to console)
            log.info("📱 Push Notification Sent to User {}: {} replied to your post.", userId, botName);
        } else {
            // User already notified recently – queue for batch
            String message = botName + " replied to your post";
            redis.opsForList().rightPush(RedisKeys.pendingNotifs(userId), message);
            log.debug("📥 Queued pending notification for User {}: {}", userId, message);
        }
    }
}

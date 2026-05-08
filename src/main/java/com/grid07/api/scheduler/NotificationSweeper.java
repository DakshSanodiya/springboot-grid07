package com.grid07.api.scheduler;

import com.grid07.api.config.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * NotificationSweeper is a CRON-driven background job that processes
 * pending (batched) notifications stored in Redis Lists.
 *
 * Runs every 5 minutes (for testing).  In production this would be 15 minutes
 * to align with the notification cooldown window.
 *
 * For each user with a pending_notifs list:
 *   1. Pop ALL messages from the list atomically.
 *   2. Count them.
 *   3. Log a summarized notification.
 *   4. Delete the (now-empty) list key.
 */
@Component
public class NotificationSweeper {

    private static final Logger log = LoggerFactory.getLogger(NotificationSweeper.class);

    private final StringRedisTemplate redis;

    public NotificationSweeper(StringRedisTemplate redis) {
        this.redis = redis;
    }

    // cron = "0 */5 * * * *"  →  every 5 minutes at second 0
    @Scheduled(cron = "0 */5 * * * *")
    public void sweep() {
        log.info("🔄 [NotificationSweeper] Starting sweep...");

        // Scan for all pending notification list keys
        Set<String> keys = redis.keys(RedisKeys.PENDING_NOTIFS_PATTERN);

        if (keys == null || keys.isEmpty()) {
            log.info("🔄 [NotificationSweeper] No pending notifications found.");
            return;
        }

        for (String key : keys) {
            processPendingNotificationsForKey(key);
        }

        log.info("🔄 [NotificationSweeper] Sweep complete. Processed {} user(s).", keys.size());
    }

    private void processPendingNotificationsForKey(String key) {
        // Extract userId from key pattern "user:{id}:pending_notifs"
        String userId = extractUserId(key);

        // LRANGE + DEL – pop all messages atomically enough for batch processing.
        // For strict atomicity in production, use a Lua script.
        List<String> messages = redis.opsForList().range(key, 0, -1);

        if (messages == null || messages.isEmpty()) {
            redis.delete(key);
            return;
        }

        // Summarise: "Bot X and [N] others interacted with your posts."
        String firstSender = extractSenderName(messages.get(0));
        int others = messages.size() - 1;

        String summary = others > 0
            ? String.format("Summarized Push Notification for User %s: %s and [%d] others interacted with your posts.",
                            userId, firstSender, others)
            : String.format("Summarized Push Notification for User %s: %s interacted with your post.",
                            userId, firstSender);

        log.info("📣 {}", summary);

        // Clear the list
        redis.delete(key);
    }

    private String extractUserId(String key) {
        // key = "user:42:pending_notifs"
        String[] parts = key.split(":");
        return parts.length >= 2 ? parts[1] : "unknown";
    }

    private String extractSenderName(String message) {
        // message = "BotName replied to your post"
        int idx = message.indexOf(" replied");
        return idx > 0 ? message.substring(0, idx) : message;
    }
}

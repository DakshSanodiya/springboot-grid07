package com.grid07.api.config;

/**
 * Centralised Redis key definitions.
 * Using constants avoids typo bugs when keys are referenced across services.
 */
public final class RedisKeys {

    private RedisKeys() {}

    /** Virality score for a post. Value: integer. */
    public static String viralityScore(Long postId) {
        return "post:" + postId + ":virality_score";
    }

    /** Total number of bot comments on a post. Value: integer. */
    public static String botCount(Long postId) {
        return "post:" + postId + ":bot_count";
    }

    /**
     * Cooldown key: a specific bot cannot interact with a specific human
     * more than once per 10 minutes. Key expires (TTL=600s) to auto-reset.
     */
    public static String botHumanCooldown(Long botId, Long humanId) {
        return "cooldown:bot_" + botId + ":human_" + humanId;
    }

    /**
     * Notification cooldown: prevents sending a push notification to a user
     * more than once in 15 minutes. Key expires (TTL=900s).
     */
    public static String notifCooldown(Long userId) {
        return "notif_cooldown:user_" + userId;
    }

    /**
     * Redis List holding pending (batched) notification strings for a user.
     */
    public static String pendingNotifs(Long userId) {
        return "user:" + userId + ":pending_notifs";
    }

    /** Pattern to scan for all pending notification lists. */
    public static final String PENDING_NOTIFS_PATTERN = "user:*:pending_notifs";
}

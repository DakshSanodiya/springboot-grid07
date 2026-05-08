package com.grid07.api.service;

import com.grid07.api.config.AppProperties;
import com.grid07.api.config.RedisKeys;
import com.grid07.api.exception.GuardrailException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * GuardrailService enforces the three atomic safety caps for bot interactions.
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * 1. HORIZONTAL CAP  – max 100 bot replies per post
 *    Implementation: Redis INCR on post:{id}:bot_count.
 *    We increment FIRST, then check. If the resulting value is > cap we
 *    decrement and reject.  This is still a single atomic INCR per request and
 *    guarantees that exactly 100 bots succeed, even under 200-concurrent load.
 *
 * 2. VERTICAL CAP    – max 20 depth levels
 *    Implementation: pure integer comparison; depth comes from the request.
 *
 * 3. COOLDOWN CAP    – one bot-human pair cannot interact more than once / 10 min
 *    Implementation: Redis SET NX EX (set-if-not-exists with TTL).
 *    SET NX is atomic: only the first caller succeeds.
 * ─────────────────────────────────────────────────────────────────────────────
 */
@Service
public class GuardrailService {

    private final StringRedisTemplate redis;
    private final AppProperties props;

    public GuardrailService(StringRedisTemplate redis, AppProperties props) {
        this.redis = redis;
        this.props = props;
    }

    /**
     * Runs all three guardrail checks before a bot is allowed to comment.
     *
     * @param postId      the target post
     * @param botId       the acting bot
     * @param humanId     the human who owns the post/comment being replied to
     * @param depthLevel  the intended comment depth
     * @throws GuardrailException if any check fails
     */
    public void checkAndReserveForBotComment(Long postId, Long botId, Long humanId, int depthLevel) {
        checkVerticalCap(depthLevel);
        checkCooldownCap(botId, humanId);
        checkAndIncrementHorizontalCap(postId);
    }

    // -------------------------------------------------------------------------
    // Vertical Cap
    // -------------------------------------------------------------------------

    private void checkVerticalCap(int depthLevel) {
        if (depthLevel > props.getGuardrails().getVerticalCap()) {
            throw new GuardrailException(
                HttpStatus.TOO_MANY_REQUESTS,
                "Vertical cap exceeded: thread depth cannot exceed " +
                props.getGuardrails().getVerticalCap() + " levels."
            );
        }
    }

    // -------------------------------------------------------------------------
    // Cooldown Cap (SET NX EX – atomic)
    // -------------------------------------------------------------------------

    private void checkCooldownCap(Long botId, Long humanId) {
        String key = RedisKeys.botHumanCooldown(botId, humanId);
        long ttl = props.getRedis().getCooldownTtlSeconds();

        // setIfAbsent maps to Redis SET NX EX – returns true only when key was
        // freshly created (i.e., no prior interaction within the TTL window).
        Boolean isNew = redis.opsForValue().setIfAbsent(key, "1", Duration.ofSeconds(ttl));
        if (Boolean.FALSE.equals(isNew)) {
            throw new GuardrailException(
                HttpStatus.TOO_MANY_REQUESTS,
                "Cooldown cap: Bot " + botId + " cannot interact with User " + humanId +
                " again yet. Try again in " + (ttl / 60) + " minutes."
            );
        }
    }

    // -------------------------------------------------------------------------
    // Horizontal Cap (INCR-then-check – atomic increment)
    // -------------------------------------------------------------------------

    private void checkAndIncrementHorizontalCap(Long postId) {
        String key = RedisKeys.botCount(postId);
        int cap = props.getGuardrails().getHorizontalCap();

        // INCR is atomic – no race between read and write.
        Long newCount = redis.opsForValue().increment(key);

        if (newCount == null || newCount > cap) {
            // We over-shot; roll back the counter so audits stay accurate.
            redis.opsForValue().decrement(key);
            throw new GuardrailException(
                HttpStatus.TOO_MANY_REQUESTS,
                "Horizontal cap exceeded: post " + postId + " already has " +
                cap + " bot replies."
            );
        }
    }

    /**
     * Roll back the horizontal cap reservation if the DB write fails.
     * Called from PostService's catch block to keep Redis and Postgres in sync.
     */
    public void rollbackHorizontalCap(Long postId) {
        redis.opsForValue().decrement(RedisKeys.botCount(postId));
    }

    /**
     * Roll back the cooldown reservation if the DB write fails.
     * Without this, a failed bot comment would permanently consume the bot's
     * cooldown slot for 10 minutes.
     */
    public void rollbackCooldown(Long botId, Long humanId) {
        redis.delete(RedisKeys.botHumanCooldown(botId, humanId));
    }

    public Long getBotCount(Long postId) {
        String val = redis.opsForValue().get(RedisKeys.botCount(postId));
        return val == null ? 0L : Long.parseLong(val);
    }
}

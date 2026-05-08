package com.grid07.api.service;

import com.grid07.api.config.RedisKeys;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * ViralityService maintains real-time virality scores in Redis.
 *
 * Scores are additive:
 *   Bot Reply    → +1
 *   Human Like   → +20
 *   Human Comment→ +50
 *
 * Redis INCRBY is atomic and handles concurrent updates safely without locks.
 */
@Service
public class ViralityService {

    private final StringRedisTemplate redis;

    public ViralityService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void recordBotReply(Long postId) {
        redis.opsForValue().increment(RedisKeys.viralityScore(postId), 1);
    }

    public void recordHumanLike(Long postId) {
        redis.opsForValue().increment(RedisKeys.viralityScore(postId), 20);
    }

    public void recordHumanComment(Long postId) {
        redis.opsForValue().increment(RedisKeys.viralityScore(postId), 50);
    }

    public Long getScore(Long postId) {
        String val = redis.opsForValue().get(RedisKeys.viralityScore(postId));
        return val == null ? 0L : Long.parseLong(val);
    }
}

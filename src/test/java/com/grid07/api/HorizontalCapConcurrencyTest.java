package com.grid07.api;

import com.grid07.api.config.AppProperties;
import com.grid07.api.config.RedisKeys;
import com.grid07.api.service.GuardrailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HorizontalCapConcurrencyTest validates that EXACTLY 100 bot comments are
 * allowed when 200 concurrent requests hit the horizontal cap guardrail.
 *
 * This test requires a running Redis instance (the Docker container).
 * Run with: mvn test -Dtest=HorizontalCapConcurrencyTest
 */
@SpringBootTest
class HorizontalCapConcurrencyTest {

    @Autowired private GuardrailService guardrailService;
    @Autowired private StringRedisTemplate redis;
    @Autowired private AppProperties props;

    private static final Long TEST_POST_ID  = 9999L;
    private static final Long TEST_BOT_BASE = 10000L;   // unique botId per thread
    private static final Long TEST_HUMAN_ID = 1L;

    @BeforeEach
    void cleanRedis() {
        // Remove any leftover keys from prior runs
        redis.delete(RedisKeys.botCount(TEST_POST_ID));
        // Remove cooldown keys for test bots
        for (int i = 0; i < 200; i++) {
            redis.delete(RedisKeys.botHumanCooldown(TEST_BOT_BASE + i, TEST_HUMAN_ID));
        }
    }

    @Test
    void horizontalCap_shouldAllowExactly100OutOf200ConcurrentBotRequests() throws InterruptedException {
        int threads = 200;
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger rejectedCount = new AtomicInteger(0);

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch  = new CountDownLatch(threads);

        ExecutorService pool = Executors.newFixedThreadPool(threads);

        for (int i = 0; i < threads; i++) {
            final long botId = TEST_BOT_BASE + i;
            pool.submit(() -> {
                try {
                    startLatch.await(); // all threads wait here for simultaneous start
                    guardrailService.checkAndReserveForBotComment(
                        TEST_POST_ID, botId, TEST_HUMAN_ID, 0
                    );
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    rejectedCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown(); // fire all 200 threads simultaneously
        doneLatch.await();      // wait for all to finish
        pool.shutdown();

        int cap = props.getGuardrails().getHorizontalCap(); // 100

        System.out.printf("✅ Successes:  %d%n", successCount.get());
        System.out.printf("🚫 Rejected:   %d%n", rejectedCount.get());
        System.out.printf("📊 Redis count: %s%n",
            redis.opsForValue().get(RedisKeys.botCount(TEST_POST_ID)));

        assertThat(successCount.get()).isEqualTo(cap);
        assertThat(rejectedCount.get()).isEqualTo(threads - cap);
    }
}

package com.grid07.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Redis redis = new Redis();
    private Guardrails guardrails = new Guardrails();

    public Redis getRedis() { return redis; }
    public Guardrails getGuardrails() { return guardrails; }

    public static class Redis {
        private long cooldownTtlSeconds = 600;
        private long notifCooldownTtlSeconds = 900;

        public long getCooldownTtlSeconds() { return cooldownTtlSeconds; }
        public void setCooldownTtlSeconds(long v) { this.cooldownTtlSeconds = v; }

        public long getNotifCooldownTtlSeconds() { return notifCooldownTtlSeconds; }
        public void setNotifCooldownTtlSeconds(long v) { this.notifCooldownTtlSeconds = v; }
    }

    public static class Guardrails {
        private int horizontalCap = 100;
        private int verticalCap = 20;

        public int getHorizontalCap() { return horizontalCap; }
        public void setHorizontalCap(int v) { this.horizontalCap = v; }

        public int getVerticalCap() { return verticalCap; }
        public void setVerticalCap(int v) { this.verticalCap = v; }
    }
}

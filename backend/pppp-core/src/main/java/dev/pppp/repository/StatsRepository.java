package dev.pppp.repository;

import dev.pppp.config.PpppProperties;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Totals and activity kept for the metrics. Redis hash "pibs:stats" (field -> running total: giftsSent,
 * giftsDelivered, accessAccepted, accessWaitSeconds, accessRejected); sets "pibs:active:{yyyy-mm-dd}" (UTC) of the
 * players who played that day, kept 40 days; "pibs:weekly:{yyyy-mm-dd}" (that Sunday) the weekly report's JSON as it
 * stood at 10:00 Amsterdam time, kept 60 days.
 */
@Repository
public class StatsRepository {
    static final String STATS = "pibs:stats";
    private static final String ACTIVE = "pibs:active:";
    /** pppp.retention.active-days and weekly-reports. */
    private final Duration keepActive, keepWeekly;

    private final StringRedisTemplate redis;

    public StatsRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keepActive = props.retention().activeDays();
        this.keepWeekly = props.retention().weeklyReports();
    }

    private static final String WEEKLY = "pibs:weekly:";

    public String weekly(java.time.LocalDate sunday) {
        return redis.opsForValue().get(WEEKLY + sunday);
    }

    /** Stores the week's report unless one is there already (two requests at once). */
    public void weekly(java.time.LocalDate sunday, String json) {
        redis.opsForValue().setIfAbsent(WEEKLY + sunday, json, keepWeekly);
    }

    public void add(String field, long by) {
        redis.opsForHash().increment(STATS, field, by);
    }

    public Map<String, Long> totals() {
        Map<String, Long> out = new HashMap<>();
        redis.<String, String>opsForHash().entries(STATS).forEach((k, v) -> out.put(k, Long.parseLong(v)));
        return out;
    }

    public void active(String userId, java.time.LocalDate day) {
        String key = ACTIVE + day;
        redis.opsForSet().add(key, userId);
        redis.expire(key, keepActive);
    }

    /** Everyone who played on any of these days. */
    public Set<String> active(List<java.time.LocalDate> days) {
        return redis.opsForSet().union(days.stream().map(d -> ACTIVE + d).toList());
    }
}

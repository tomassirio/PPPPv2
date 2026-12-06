package dev.pppp.repository;

import dev.pppp.config.PpppProperties;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * The weekly report by email. "pibs:weekly:subscribers": the players who opted in (a set of user ids; kept across a
 * player reset, like key bindings). "pibs:weekly:mailed:{sunday}": who that Sunday's mail already went to, so a
 * restart or the next hourly run never mails anyone twice (kept as long as the reports).
 */
@Repository
public class WeeklyMailRepository {
    private static final String SUBSCRIBERS = "pibs:weekly:subscribers";

    private final StringRedisTemplate redis;
    private final Duration keep;

    public WeeklyMailRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keep = props.retention().weeklyReports();
    }

    public boolean subscribed(String userId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(SUBSCRIBERS, userId));
    }

    public void subscribe(String userId, boolean on) {
        if (on) redis.opsForSet().add(SUBSCRIBERS, userId);
        else redis.opsForSet().remove(SUBSCRIBERS, userId);
    }

    public Set<String> subscribers() {
        Set<String> s = redis.opsForSet().members(SUBSCRIBERS);
        return s == null ? Set.of() : s;
    }

    /** True when this Sunday's mail has not gone to them yet; marks it as gone. */
    public boolean claim(LocalDate sunday, String userId) {
        String key = mailed(sunday);
        Long added = redis.opsForSet().add(key, userId);
        redis.expire(key, keep);
        return added != null && added > 0;
    }

    /** A send that failed: the next run tries again. */
    public void unclaim(LocalDate sunday, String userId) {
        redis.opsForSet().remove(mailed(sunday), userId);
    }

    private static String mailed(LocalDate sunday) {
        return "pibs:weekly:mailed:" + sunday;
    }
}

package dev.pppp.repository;

import dev.pppp.config.PpppProperties;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Where each player stood when today began (UTC), for the scoreboard's up / down arrows: the Redis hash
 * "pibs:ranks:{yyyy-mm-dd}" (userId -> rank, 1 first), kept 3 days. A player gets today's entry the first time the
 * standings are read today (one who starts playing later: their rank then).
 */
@Repository
public class RankRepository {
    private final StringRedisTemplate redis;
    /** pppp.retention.ranks; pppp.days.zone: where today starts. */
    private final Duration keep;
    private final ZoneId zone;

    public RankRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keep = props.retention().ranks();
        this.zone = props.days().zone();
    }

    /** Today's starting ranks, after filling in anyone in ranking (best first) not in them yet. */
    public Map<String, Integer> today(List<String> ranking) {
        String key = "pibs:ranks:" + LocalDate.now(zone);
        for (int i = 0; i < ranking.size(); i++) redis.opsForHash().putIfAbsent(key, ranking.get(i), Integer.toString(i + 1));
        redis.expire(key, keep);
        Map<String, Integer> out = new HashMap<>();
        redis.<String, String>opsForHash().entries(key).forEach((u, r) -> out.put(u, Integer.parseInt(r)));
        return out;
    }
}

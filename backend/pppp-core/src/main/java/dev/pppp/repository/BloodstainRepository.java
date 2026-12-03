package dev.pppp.repository;

import dev.pppp.config.PpppProperties;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.model.Bloodstain;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Bloodstains in the Redis hash "pibs:bloodstains" (id -> Bloodstain as JSON), and every blackout of the last 40 days
 * in the sorted set "pibs:blackouts" (the stain's JSON, scored by its time): stains go after pppp.retention.bloodstains, the weekly report
 * counts a week.
 */
@Repository
public class BloodstainRepository {
    private static final String KEY = "pibs:bloodstains", REACTIONS = "pibs:bloodstains:reactions:", BLACKOUTS = "pibs:blackouts";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final StringRedisTemplate redis;

    /** pppp.retention.blackouts, in ms. */
    private final long keepBlackouts;

    public BloodstainRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keepBlackouts = props.retention().blackouts().toMillis();
    }

    public List<Bloodstain> all() {
        List<Bloodstain> out = new ArrayList<>();
        for (Object v : redis.opsForHash().values(KEY)) {
            try {
                out.add(JSON.readValue(v.toString(), Bloodstain.class));
            } catch (JsonProcessingException ignored) {
                // a broken entry is skipped
            }
        }
        return out;
    }

    public void save(Bloodstain stain) {
        String json = json(stain);
        redis.opsForHash().put(KEY, stain.id(), json);
        redis.opsForZSet().add(BLACKOUTS, json, stain.at());
        redis.opsForZSet().removeRangeByScore(BLACKOUTS, 0, System.currentTimeMillis() - keepBlackouts);
    }

    /** Blackouts between from and to (epoch ms), oldest first. Stains from before the log existed are logged first. */
    public List<Bloodstain> blackouts(long from, long to) {
        all().forEach(s -> redis.opsForZSet().addIfAbsent(BLACKOUTS, json(s), s.at()));
        List<Bloodstain> out = new ArrayList<>();
        var range = redis.opsForZSet().rangeByScore(BLACKOUTS, from, to);
        if (range == null) return out;
        for (String v : range) {
            try {
                out.add(JSON.readValue(v, Bloodstain.class));
            } catch (JsonProcessingException ignored) {
                // a broken entry is skipped
            }
        }
        return out;
    }

    private static String json(Bloodstain stain) {
        try {
            return JSON.writeValueAsString(stain);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public void delete(String id) {
        redis.opsForHash().delete(KEY, id);
        redis.delete(REACTIONS + id);
    }

    /** Who reacted to a stain and with what: "pibs:bloodstains:reactions:{stainId}", user -> reaction. */
    public java.util.Map<String, String> reactions(String id) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        redis.opsForHash().entries(REACTIONS + id).forEach((k, v) -> out.put(k.toString(), v.toString()));
        return out;
    }

    /** Sets the user's reaction to a stain, or with null takes it back. */
    public void react(String id, String userId, String reaction) {
        if (reaction == null) redis.opsForHash().delete(REACTIONS + id, userId);
        else redis.opsForHash().put(REACTIONS + id, userId, reaction);
    }
}

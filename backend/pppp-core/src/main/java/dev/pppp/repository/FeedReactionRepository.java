package dev.pppp.repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/** Reactions to activity feed entries: Redis hash "pibs:feed:reactions:{entryId}" (user -> reaction), 30 days. */
@Repository
public class FeedReactionRepository {
    private static final String KEY = "pibs:feed:reactions:";
    private static final Duration KEEP = Duration.ofDays(30);

    private final StringRedisTemplate redis;

    public FeedReactionRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Sets the user's reaction to an entry, or with null takes it back. */
    public void react(String entryId, String userId, String reaction) {
        if (reaction == null) {
            redis.opsForHash().delete(KEY + entryId, userId);
            return;
        }
        redis.opsForHash().put(KEY + entryId, userId, reaction);
        redis.expire(KEY + entryId, KEEP);
    }

    /** user -> reaction. */
    public Map<String, String> who(String entryId) {
        Map<String, String> out = new TreeMap<>();
        redis.opsForHash().entries(KEY + entryId).forEach((k, v) -> out.put(k.toString(), v.toString()));
        return out;
    }

    /** The entry's reactions as reaction -> user ids (sorted), as chat lines carry them. */
    public Map<String, List<String>> reactions(String entryId) {
        Map<String, List<String>> out = new TreeMap<>();
        who(entryId).forEach((user, reaction) -> out.computeIfAbsent(reaction, r -> new ArrayList<>()).add(user));
        return out;
    }
}

package dev.pppp.repository;

import dev.pppp.config.PpppProperties;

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
    private final StringRedisTemplate redis;
    /** pppp.retention.feed-reactions. */
    private final Duration keep;

    public FeedReactionRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keep = props.retention().feedReactions();
    }

    /** Sets the user's reaction to an entry, or with null takes it back. */
    public void react(String entryId, String userId, String reaction) {
        if (reaction == null) {
            redis.opsForHash().delete(KEY + entryId, userId);
            return;
        }
        redis.opsForHash().put(KEY + entryId, userId, reaction);
        redis.expire(KEY + entryId, keep);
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

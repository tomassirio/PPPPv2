package dev.pppp.repository;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Mystery Gifts waiting to reach a player's PC: the Redis list "pibs:gifts:{userId}", oldest first, each entry
 * "{gift id}:{quantity}" (MysteryGifts.CATALOG).
 */
@Repository
public class GiftRepository {
    private final StringRedisTemplate redis;

    public GiftRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void add(String userId, String giftId, int quantity) {
        redis.opsForList().rightPush(key(userId), giftId + ":" + quantity);
        redis.opsForHash().increment(StatsRepository.STATS, "giftsSent", 1);
    }

    /** That waiting gift (an entry of {@link #all}) reached the player's game. */
    public void delivered(String userId, String entry) {
        drop(userId, entry);
        redis.opsForHash().increment(StatsRepository.STATS, "giftsDelivered", 1);
    }

    /** Every gift waiting for the player, oldest first. */
    public java.util.List<String> all(String userId) {
        return redis.opsForList().range(key(userId), 0, -1);
    }

    /** Takes that waiting gift (the oldest of its kind) out of the list. */
    public void drop(String userId, String entry) {
        redis.opsForList().remove(key(userId), 1, entry);
    }

    /** Gifts still waiting for these players. */
    public long waiting(java.util.Collection<String> userIds) {
        return userIds.stream().mapToLong(id -> java.util.Objects.requireNonNullElse(redis.opsForList().size(key(id)), 0L)).sum();
    }

    /** Every gift still waiting for the player (a reset run). */
    public void clear(String userId) {
        redis.delete(key(userId));
    }

    private static String key(String userId) {
        return "pibs:gifts:" + userId;
    }
}

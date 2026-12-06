package dev.pppp.repository;

import java.time.Duration;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Terminal sign-ins (TerminalLogins): hash "pibs:terminal:code:{code}" {secret, user} while a code waits for a browser
 * to approve it; string "pibs:terminal:token:{sha256 of the token}" = user id for each terminal signed in.
 */
@Repository
public class TerminalLoginRepository {
    private final StringRedisTemplate redis;

    public TerminalLoginRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** False when the code is taken. */
    public boolean saveCode(String code, String secret, Duration ttl) {
        String key = codeKey(code);
        if (!Boolean.TRUE.equals(redis.opsForHash().putIfAbsent(key, "secret", secret))) return false;
        redis.expire(key, ttl);
        return true;
    }

    /** {secret, user?}; empty when the code is unknown or expired. */
    public Map<Object, Object> code(String code) {
        return redis.opsForHash().entries(codeKey(code));
    }

    public void approve(String code, String userId) {
        redis.opsForHash().put(codeKey(code), "user", userId);
    }

    public void deleteCode(String code) {
        redis.delete(codeKey(code));
    }

    public void saveToken(String hash, String userId, Duration ttl) {
        redis.opsForValue().set(tokenKey(hash), userId, ttl);
    }

    public String user(String hash) {
        return redis.opsForValue().get(tokenKey(hash));
    }

    public void deleteToken(String hash) {
        redis.delete(tokenKey(hash));
    }

    private static String codeKey(String code) {
        return "pibs:terminal:code:" + code;
    }

    private static String tokenKey(String hash) {
        return "pibs:terminal:token:" + hash;
    }
}

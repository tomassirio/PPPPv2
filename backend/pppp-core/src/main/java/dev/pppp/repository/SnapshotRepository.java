package dev.pppp.repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Repository;

/**
 * Every key of Redis as tools/eol-report/dump.py copies it ({key: {type, value}}; sessions and terminal tokens left
 * out), so the End of Life Report can be made from the copy taken at the end of service.
 */
@Repository
public class SnapshotRepository {
    private final StringRedisTemplate redis;

    public SnapshotRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public Map<String, Object> dump() {
        Map<String, Object> out = new TreeMap<>();
        try (Cursor<String> keys = redis.scan(ScanOptions.scanOptions().count(1000).build())) {
            keys.forEachRemaining(k -> {
                if (k.startsWith("spring:") || k.startsWith("pibs:terminal:")) return;
                DataType type = redis.type(k);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("type", type == null ? "none" : type.code());
                entry.put("value", value(k, type));
                out.put(k, entry);
            });
        }
        return out;
    }

    private Object value(String k, DataType type) {
        if (type == null) return null;
        return switch (type) {
            case STRING -> redis.opsForValue().get(k);
            case HASH -> redis.opsForHash().entries(k);
            case LIST -> redis.opsForList().range(k, 0, -1);
            case SET -> new ArrayList<>(new TreeSet<>(redis.opsForSet().members(k)));
            case ZSET -> {
                List<List<Object>> rows = new ArrayList<>();
                for (TypedTuple<String> t : redis.opsForZSet().rangeWithScores(k, 0, -1)) rows.add(List.of(t.getValue(), t.getScore()));
                yield rows;
            }
            case STREAM -> redis.opsForStream().range(k, Range.unbounded()).stream()
                    .map(r -> List.of(r.getId().getValue(), r.getValue())).toList();
            default -> null;
        };
    }
}

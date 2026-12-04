package dev.pppp.repository;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Reign;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Who has been #1 on the scoreboard, and for how long. Hash "pibs:reign" {user, since}: the current #1 and since when
 * (epoch ms); sorted set "pibs:reigns" ("user|from|to" scored by to): every ended run, kept pppp.retention.reigns (the
 * weekly report reads it); hash "pibs:reign:best" (user -> "from|to"): each player's longest ended run, kept for good.
 * "pibs:reign:filled": set once the runs from before tracking began were filled in (backfill).
 */
@Repository
public class ReignRepository {
    private static final String CURRENT = "pibs:reign", ENDED = "pibs:reigns", BEST = "pibs:reign:best",
            FILLED = "pibs:reign:filled";

    private final StringRedisTemplate redis;
    private final Duration keep;

    public ReignRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keep = props.retention().reigns();
    }

    /** The run going on now, read at {@code now}; null before anyone was first. */
    public Reign current(long now) {
        Map<String, String> c = redis.<String, String>opsForHash().entries(CURRENT);
        if (c.get("user") == null || c.get("since") == null) return null;
        return new Reign(c.get("user"), Long.parseLong(c.get("since")), now, true);
    }

    /** user is #1 at {@code now}: when that is someone new, the last run ends and theirs begins. */
    public void crown(String user, long now) {
        Reign was = current(now);
        if (was != null && was.user().equals(user)) return;
        if (was != null) end(was);
        redis.opsForHash().putAll(CURRENT, Map.of("user", user, "since", Long.toString(now)));
    }

    /** Whether the runs from before tracking began were filled in yet. */
    public boolean filled() {
        return Boolean.TRUE.equals(redis.hasKey(FILLED));
    }

    /**
     * Once: the runs from before tracking began (oldest first, worked out from the stream) go in as if they had been
     * watched; the last one, when it is the current #1's and reaches their run, becomes its start.
     */
    public void backfill(List<Reign> past) {
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(FILLED, Long.toString(System.currentTimeMillis())))) return;
        Reign c = current(System.currentTimeMillis());
        for (int i = 0; i < past.size(); i++) {
            Reign r = past.get(i);
            if (i == past.size() - 1 && c != null && r.user().equals(c.user()) && r.to() >= c.from())
                redis.opsForHash().put(CURRENT, "since", Long.toString(r.from()));
            else end(r);
        }
    }

    private void end(Reign r) {
        redis.opsForZSet().add(ENDED, r.user() + "|" + r.from() + "|" + r.to(), r.to());
        redis.opsForZSet().removeRangeByScore(ENDED, 0, r.to() - keep.toMillis());
        Reign best = best().get(r.user());
        if (best == null || r.ms() > best.ms()) redis.opsForHash().put(BEST, r.user(), r.from() + "|" + r.to());
    }

    /** Each player's longest ended run. */
    private Map<String, Reign> best() {
        Map<String, Reign> out = new HashMap<>();
        redis.<String, String>opsForHash().entries(BEST).forEach((u, v) -> {
            String[] p = v.split("\\|");
            out.put(u, new Reign(u, Long.parseLong(p[0]), Long.parseLong(p[1]), false));
        });
        return out;
    }

    /** Each player's longest run, the one going on now included. */
    public Map<String, Reign> longest(long now) {
        Map<String, Reign> out = best();
        Reign c = current(now);
        if (c != null) out.merge(c.user(), c, (a, b) -> b.ms() >= a.ms() ? b : a);
        return out;
    }

    /** Who had the longest run of all (the medal), null when nobody has been first yet. */
    public String holder(long now) {
        return longest(now).values().stream().max(Comparator.comparingLong(Reign::ms)).map(Reign::user).orElse(null);
    }

    /** The runs that overlap [from, to), oldest first, cut to it; the one going on now included. */
    public List<Reign> between(long from, long to) {
        List<Reign> out = new ArrayList<>();
        Set<String> ended = redis.opsForZSet().rangeByScore(ENDED, from, Double.POSITIVE_INFINITY);
        for (String e : ended == null ? Set.<String>of() : ended) {
            String[] p = e.split("\\|");
            Reign r = new Reign(p[0], Long.parseLong(p[1]), Long.parseLong(p[2]), false).within(from, to);
            if (r != null) out.add(r);
        }
        Reign c = current(System.currentTimeMillis());
        if (c != null && c.within(from, to) != null) out.add(c.within(from, to));
        out.sort(Comparator.comparingLong(Reign::from));
        return out;
    }

    /** A player reset: their runs are gone (an ended run of theirs in pibs:reigns stays for that week's report). */
    public void forget(String user) {
        redis.opsForHash().delete(BEST, user);
        Reign c = current(System.currentTimeMillis());
        if (c != null && c.user().equals(user)) redis.delete(CURRENT);
    }
}

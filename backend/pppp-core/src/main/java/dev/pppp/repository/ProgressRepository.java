package dev.pppp.repository;

import dev.pppp.config.PpppProperties;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.model.HallOfFameEntry;
import dev.pppp.model.Progress;
import dev.pppp.model.ScoreEvent;
import dev.pppp.model.TrainerCard;
import dev.pppp.model.TrainerLog;
import dev.pppp.model.TrainerScore;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.RedisStreamCommands.XAddOptions;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

/**
 * The scoreboard's Redis keys: "pibs:progress:{userId}", a hash {badges, caught, seen ('|'-joined names), level,
 * hallOfFame} of everything already awarded; "pibs:achievements:{userId}", a hash of achievement id -> unlock time
 * (epoch ms); "pibs:trainer:{userId}", a hash of the latest Trainer Score {score, title, grade, story, pokedex,
 * collection, team, keyItems, side, rarities} and card (JSON {@link TrainerCard}: party, location, playTime,
 * badge bitmasks, trainerName); "pibs:history:{userId}", a JSON {@link TrainerLog} (phone contacts and link partners
 * ever seen, eggs hatched, trades, the Elite Four run, link battle record); "pibs:scoreboard", the ranking: a sorted set of user ids by
 * trainer score x 10,000 + achievement points (every player who picked a game is a member, from 0);
 * "pibs:events", the activity stream {user, type, detail, points, at} capped at ~10,000 entries.
 * "pibs:rematches": user id -> link battles won that paid nothing ({@link #unpayRematches}).
 * "pibs:halloffame:{userId}": Hall of Fame dates and wins over Red (below).
 */
@Repository
public class ProgressRepository {
    static final String SCOREBOARD = "pibs:scoreboard", EVENTS = "pibs:events", REMATCHES = "pibs:rematches";

    private final StringRedisTemplate redis;
    private final ObjectMapper json;

    /** pppp.retention.events: the stream's length (about). */
    private final int keepEvents;

    public ProgressRepository(StringRedisTemplate redis, ObjectMapper json, PpppProperties props) {
        this.redis = redis;
        this.keepEvents = props.retention().events();
        this.json = json;
    }

    /** What the player was already awarded for; EMPTY when nothing is stored. */
    public Progress progress(String userId) {
        Map<Object, Object> h = redis.opsForHash().entries(key(userId));
        if (h.isEmpty()) return Progress.EMPTY;
        return new Progress(names(h.get("badges")), names(h.get("caught")), names(h.get("seen")),
                Integer.parseInt((String) h.getOrDefault("level", "0")), "true".equals(h.get("hallOfFame")));
    }

    /** Stores the progress and appends its events, in one transaction. */
    public void award(String userId, Progress p, List<ScoreEvent> events) {
        Map<String, String> hash = Map.of("badges", String.join("|", p.badges()), "caught", String.join("|", p.caught()),
                "seen", String.join("|", p.seen()), "level", Integer.toString(p.level()),
                "hallOfFame", Boolean.toString(p.hallOfFame()));
        redis.execute(new SessionCallback<Object>() {
            @Override
            @SuppressWarnings({"unchecked", "rawtypes"})
            public Object execute(RedisOperations ops) {
                ops.multi();
                ops.opsForHash().putAll(key(userId), hash);
                append(ops, events);
                ops.opsForZSet().addIfAbsent(SCOREBOARD, userId, 0); // makes the player a member of the scoreboard
                return ops.exec();
            }
        });
    }

    /** Unlock time (epoch ms) per achievement id the player unlocked. */
    public Map<String, Long> achievements(String userId) {
        Map<String, Long> out = new HashMap<>();
        redis.opsForHash().entries(achievementsKey(userId)).forEach((id, at) -> out.put((String) id, Long.parseLong((String) at)));
        return out;
    }

    /** The card stored with the Trainer Score (JSON field "card"); EMPTY when none or unreadable. */
    public TrainerCard card(String userId) {
        Object v = redis.opsForHash().get(trainerKey(userId), "card");
        if (v == null) return TrainerCard.EMPTY;
        try {
            return json.readValue(v.toString(), TrainerCard.class);
        } catch (JsonProcessingException e) {
            return TrainerCard.EMPTY;
        }
    }

    /** Stores the card; drops the older "party" field ("155:12,16:5"), which the card replaces. */
    public void saveCard(String userId, TrainerCard card) {
        try {
            redis.opsForHash().put(trainerKey(userId), "card", json.writeValueAsString(card));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        redis.opsForHash().delete(trainerKey(userId), "party");
    }

    /** How far the player is towards each achievement that counts up (JSON field "counts": id -> count); empty when none. */
    public Map<String, Integer> counts(String userId) {
        Object v = redis.opsForHash().get(trainerKey(userId), "counts");
        if (v == null) return Map.of();
        try {
            return json.readValue(v.toString(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Integer>>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    public void saveCounts(String userId, Map<String, Integer> counts) {
        try {
            redis.opsForHash().put(trainerKey(userId), "counts", json.writeValueAsString(counts));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What the achievements remembered of the player; EMPTY when none or unreadable. */
    public TrainerLog log(String userId) {
        String v = redis.opsForValue().get(historyKey(userId));
        if (v == null) return TrainerLog.EMPTY;
        try {
            return json.readValue(v, TrainerLog.class);
        } catch (JsonProcessingException e) {
            return TrainerLog.EMPTY;
        }
    }

    public void saveLog(String userId, TrainerLog log) {
        try {
            redis.opsForValue().set(historyKey(userId), json.writeValueAsString(log));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The player's latest Trainer Score; ZERO when none is stored. */
    public TrainerScore trainer(String userId) {
        Map<Object, Object> h = redis.opsForHash().entries(trainerKey(userId));
        if (!h.containsKey("score")) return TrainerScore.ZERO; // the card can be there before a score
        return new TrainerScore(i(h, "score"), (String) h.get("title"), (String) h.get("grade"), i(h, "story"),
                i(h, "pokedex"), i(h, "collection"), i(h, "team"), i(h, "keyItems"), i(h, "side"), i(h, "rarities"));
    }

    /**
     * Stores the player's Trainer Score and newly unlocked achievements, sets their rank and appends the feed
     * entries, in one transaction.
     */
    public void rate(String userId, TrainerScore t, Map<String, Long> unlocked, long rank, List<ScoreEvent> events) {
        Map<String, String> trainer = new HashMap<>(Map.of("score", s(t.score()), "title", t.title(),
                "grade", t.grade(), "story", s(t.story()), "pokedex", s(t.pokedex()), "collection", s(t.collection()),
                "team", s(t.team()), "keyItems", s(t.keyItems()), "side", s(t.side())));
        trainer.put("rarities", s(t.rarities()));
        Map<String, String> fresh = new HashMap<>();
        unlocked.forEach((id, at) -> fresh.put(id, Long.toString(at)));
        redis.execute(new SessionCallback<Object>() {
            @Override
            @SuppressWarnings({"unchecked", "rawtypes"})
            public Object execute(RedisOperations ops) {
                ops.multi();
                ops.opsForHash().putAll(trainerKey(userId), trainer);
                if (!fresh.isEmpty()) ops.opsForHash().putAll(achievementsKey(userId), fresh);
                ops.opsForZSet().add(SCOREBOARD, userId, rank);
                append(ops, events);
                return ops.exec();
            }
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void append(RedisOperations ops, List<ScoreEvent> events) {
        for (ScoreEvent e : events) {
            ops.opsForStream().add(StreamRecords.newRecord().in(EVENTS).ofMap(Map.of("user", e.user(),
                            "type", e.type(), "detail", e.detail(), "points", Integer.toString(e.points()),
                            "at", Long.toString(e.at()))),
                    XAddOptions.maxlen(keepEvents).approximateTrimming(true));
            if (e.type().equals("LINK_WIN") && e.points() == 0) ops.opsForHash().increment(REMATCHES, e.user(), 1);
        }
    }

    /** User id -> link battles won that paid no points: rematches against a Pib already beaten that day. */
    public Map<String, Integer> rematches() {
        Map<String, Integer> out = new HashMap<>();
        redis.<String, String>opsForHash().entries(REMATCHES).forEach((user, n) -> out.put(user, Integer.parseInt(n)));
        return out;
    }

    /**
     * Rewrites the stream with the given entries' points at 0, ids and order kept, and counts them as rematches; an
     * entry already at 0 is not counted again. Built beside the stream and renamed over it, all in one script, so
     * nothing appended meanwhile is lost.
     */
    private static final RedisScript<Long> UNPAY = RedisScript.of("""
            local unpaid = {}
            for _, id in ipairs(ARGV) do unpaid[id] = true end
            local n = 0
            redis.call('DEL', KEYS[3])
            for _, entry in ipairs(redis.call('XRANGE', KEYS[1], '-', '+')) do
                local id, f = entry[1], entry[2]
                if unpaid[id] then
                    local user, points
                    for i = 1, #f, 2 do
                        if f[i] == 'user' then user = f[i + 1] elseif f[i] == 'points' then points = i + 1 end
                    end
                    if f[points] ~= '0' then
                        f[points] = '0'
                        redis.call('HINCRBY', KEYS[2], user, 1)
                        n = n + 1
                    end
                end
                redis.call('XADD', KEYS[3], id, unpack(f))
            end
            if redis.call('EXISTS', KEYS[3]) == 1 then redis.call('RENAME', KEYS[3], KEYS[1]) end
            return n
            """, Long.class);

    /**
     * Takes back the points of every link battle won against a Pib already beaten that day (days as zone has them) and
     * returns how many there were. Wins with no known opponent keep theirs. Safe to run again.
     */
    public long unpayRematches(ZoneId zone) {
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().range(EVENTS, Range.unbounded());
        if (records == null) return 0;
        Set<List<Object>> paid = new HashSet<>();
        List<String> again = new ArrayList<>();
        for (MapRecord<String, Object, Object> r : records) {
            ScoreEvent e = event(r);
            if (!e.type().equals("LINK_WIN") || e.points() == 0 || e.detail().isEmpty()) continue;
            if (!paid.add(List.of(e.user(), e.detail(), Instant.ofEpochMilli(e.at()).atZone(zone).toLocalDate())))
                again.add(r.getId().getValue());
        }
        if (again.isEmpty()) return 0;
        return redis.execute(UNPAY, List.of(EVENTS, REMATCHES, EVENTS + ":rewrite"), again.toArray());
    }

    /** Removes the player's progress, achievements, Trainer Score, history, rank and every activity entry of theirs. */
    /**
     * pibs:halloffame:{userId}: the moments the game itself does not date or keep. "e4:{n}" -> epoch ms of Hall of Fame
     * entry n (the team is in the battery save); "red:{epoch ms}" -> the party (JSON list of HallOfFameEntry.Mon) as Red
     * fell on Mt. Silver; "plus:{epoch ms}" -> the same for a win over AAAA+ (AaaaPlus), counted apart.
     */
    private static final String HALL_OF_FAME = "pibs:halloffame:";

    public void saveChampion(String userId, int number, long at) {
        redis.opsForHash().put(HALL_OF_FAME + userId, "e4:" + number, Long.toString(at));
    }

    public void saveRedWin(String userId, long at, List<HallOfFameEntry.Mon> team) {
        saveWin(userId, "red:", at, team);
    }

    /** Stores a win over AAAA+; returns how many the player has now (this one included). */
    public int savePlusWin(String userId, long at, List<HallOfFameEntry.Mon> team) {
        saveWin(userId, "plus:", at, team);
        return plusWins(userId).size();
    }

    /** Stores a win over AAAA++; returns how many the player has now (this one included). */
    public int savePlusPlusWin(String userId, long at, List<HallOfFameEntry.Mon> team) {
        saveWin(userId, "plusplus:", at, team);
        return plusPlusWins(userId).size();
    }

    private void saveWin(String userId, String kind, long at, List<HallOfFameEntry.Mon> team) {
        try {
            redis.opsForHash().put(HALL_OF_FAME + userId, kind + at, json.writeValueAsString(team));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** When each Hall of Fame entry was made: number -> epoch ms (those seen happen since this was kept). */
    public Map<Integer, Long> championDates(String userId) {
        Map<Integer, Long> out = new HashMap<>();
        redis.<String, String>opsForHash().entries(HALL_OF_FAME + userId).forEach((k, v) -> {
            if (k.startsWith("e4:")) out.put(Integer.parseInt(k.substring(3)), Long.parseLong(v));
        });
        return out;
    }

    /** The player's wins over Red: epoch ms -> team, oldest first; an unreadable one is skipped. */
    public SortedMap<Long, List<HallOfFameEntry.Mon>> redWins(String userId) {
        return wins(userId, "red:");
    }

    /** The player's wins over AAAA+: epoch ms -> team, oldest first. */
    public SortedMap<Long, List<HallOfFameEntry.Mon>> plusWins(String userId) {
        return wins(userId, "plus:");
    }

    /** The player's wins over AAAA++: epoch ms -> team, oldest first. */
    public SortedMap<Long, List<HallOfFameEntry.Mon>> plusPlusWins(String userId) {
        return wins(userId, "plusplus:");
    }

    private SortedMap<Long, List<HallOfFameEntry.Mon>> wins(String userId, String kind) {
        SortedMap<Long, List<HallOfFameEntry.Mon>> out = new TreeMap<>();
        redis.<String, String>opsForHash().entries(HALL_OF_FAME + userId).forEach((k, v) -> {
            if (!k.startsWith(kind)) return;
            try {
                out.put(Long.parseLong(k.substring(kind.length())), List.of(json.readValue(v, HallOfFameEntry.Mon[].class)));
            } catch (JsonProcessingException | NumberFormatException ignored) {
                // skipped
            }
        });
        return out;
    }

    /** pibs:milestones:{userId}: achievement id -> in-game play time (minutes) when it was unlocked. */
    private static final String MILESTONES = "pibs:milestones:";

    public void saveMilestones(String userId, java.util.Collection<String> achievementIds, int playMinutes) {
        Map<String, String> m = new java.util.HashMap<>();
        achievementIds.forEach(id -> m.put(id, String.valueOf(playMinutes)));
        redis.opsForHash().putAll(MILESTONES + userId, m);
    }

    public Map<String, Integer> milestones(String userId) {
        Map<String, Integer> out = new java.util.HashMap<>();
        redis.<String, String>opsForHash().entries(MILESTONES + userId).forEach((k, v) -> out.put(k, Integer.parseInt(v)));
        return out;
    }

    public void delete(String userId) {
        redis.delete(List.of(key(userId), achievementsKey(userId), trainerKey(userId), historyKey(userId),
                MILESTONES + userId, HALL_OF_FAME + userId));
        redis.opsForZSet().remove(SCOREBOARD, userId);
        redis.opsForHash().delete(REMATCHES, userId);
        List<MapRecord<String, Object, Object>> all = redis.opsForStream().range(EVENTS, Range.unbounded());
        if (all == null) return;
        // ponytail: scans the whole stream (capped at ~10,000); fine for a rare admin action.
        RecordId[] theirs = all.stream().filter(r -> userId.equals(r.getValue().get("user")))
                .map(MapRecord::getId).toArray(RecordId[]::new);
        if (theirs.length > 0) redis.opsForStream().delete(EVENTS, theirs);
    }

    /** Every player on the scoreboard, best rank first. */
    public List<String> ranking() {
        Set<String> ids = redis.opsForZSet().reverseRange(SCOREBOARD, 0, -1);
        return ids == null ? List.of() : new ArrayList<>(ids);
    }

    public List<ScoreEvent> newest(int limit) {
        List<MapRecord<String, Object, Object>> records =
                redis.opsForStream().reverseRange(EVENTS, Range.unbounded(), Limit.limit().count(limit));
        return records == null ? List.of() : records.stream().map(ProgressRepository::event).toList();
    }

    /** The player's newest activity entries. */
    public List<ScoreEvent> newest(String userId, int limit) {
        // ponytail: scans the whole stream (capped at ~10,000) per profile view; page through it if that shows.
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().reverseRange(EVENTS, Range.unbounded());
        return records == null ? List.of() : records.stream().filter(r -> userId.equals(r.getValue().get("user")))
                .limit(limit).map(ProgressRepository::event).toList();
    }

    /** Every activity entry, oldest first. */
    public List<ScoreEvent> oldestFirst() {
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().range(EVENTS, Range.unbounded());
        return records == null ? List.of() : records.stream().map(ProgressRepository::event).toList();
    }

    /** Every activity entry of this type, newest first. */
    public List<ScoreEvent> newestOfType(String type) {
        // ponytail: scans the whole stream (capped at ~10,000), as newest(userId) does.
        List<MapRecord<String, Object, Object>> records = redis.opsForStream().reverseRange(EVENTS, Range.unbounded());
        return records == null ? List.of() : records.stream().filter(r -> type.equals(r.getValue().get("type")))
                .map(ProgressRepository::event).toList();
    }

    private static ScoreEvent event(MapRecord<String, Object, Object> r) {
        Map<Object, Object> f = r.getValue();
        return new ScoreEvent((String) f.get("user"), (String) f.get("type"), (String) f.get("detail"),
                Integer.parseInt((String) f.get("points")), Long.parseLong((String) f.get("at")));
    }

    private static Set<String> names(Object joined) {
        return joined == null || joined.toString().isEmpty() ? Set.of()
                : new LinkedHashSet<>(Arrays.asList(joined.toString().split("\\|")));
    }

    private static String key(String userId) {
        return "pibs:progress:" + userId;
    }

    private static String achievementsKey(String userId) {
        return "pibs:achievements:" + userId;
    }

    private static String trainerKey(String userId) {
        return "pibs:trainer:" + userId;
    }

    private static String historyKey(String userId) {
        return "pibs:history:" + userId;
    }

    private static String s(int n) {
        return Integer.toString(n);
    }

    private static int i(Map<Object, Object> h, String field) {
        return Integer.parseInt((String) h.getOrDefault(field, "0"));
    }
}

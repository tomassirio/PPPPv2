package dev.pppp.repository;

import dev.pppp.model.KeyBindings;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * Per-player facts in the Redis hash "pibs:player:{userId}" {game, sprite (the trainer they walk as, PlayerSprites), spriteColor (null: its own),
 * aaaaMail, cableClub, konamiGift, aaaaPlusSeen, call:{id} (AAAA's phone calls: "pending" or when it rang)}. Picking also enters the player on the scoreboard.
 * Key bindings live apart in "pibs:keys:{userId}" {up, down, left, right, a, b, start, select, fast, full, chat, scores, activity, chatTab ("" = none)}, so a reset keeps them.
 */
@Repository
public class PlayerRepository {
    private final StringRedisTemplate redis;

    public PlayerRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Write-once: false when the player already has a game (which is left as it was). */
    public boolean pickGame(String userId, String cartridgeId) {
        redis.opsForZSet().addIfAbsent(ProgressRepository.SCOREBOARD, userId, 0);
        return redis.opsForHash().putIfAbsent(key(userId), "game", cartridgeId);
    }

    /** Forgets the pick, so the player chooses again. */
    public void delete(String userId) {
        redis.delete(key(userId));
    }

    /** The picked cartridge id, or null. */
    public String game(String userId) {
        Object game = redis.opsForHash().get(key(userId), "game");
        return game == null ? null : game.toString();
    }

    /** Whether AAAA's Mail has reached this player's PC mailbox (AaaaMail); a reset forgets it with the rest. */
    public boolean aaaaMail(String userId) {
        return redis.opsForHash().hasKey(key(userId), "aaaaMail");
    }

    public void markAaaaMail(String userId) {
        redis.opsForHash().put(key(userId), "aaaaMail", String.valueOf(System.currentTimeMillis()));
    }

    /** AAAA's phone calls (AaaaCalls): call id -> "pending" or the epoch ms it rang; fields "call:{id}". */
    public Map<String, String> aaaaCalls(String userId) {
        Map<String, String> calls = new java.util.HashMap<>();
        redis.<String, String>opsForHash().entries(key(userId)).forEach((k, v) -> {
            if (k.startsWith("call:")) calls.put(k.substring(5), v);
        });
        return calls;
    }

    /** Write-once: false when this call was queued (or rang) before. */
    public boolean queueAaaaCall(String userId, String call) {
        return redis.opsForHash().putIfAbsent(key(userId), "call:" + call, "pending");
    }

    public void madeAaaaCall(String userId, String call) {
        redis.opsForHash().put(key(userId), "call:" + call, String.valueOf(System.currentTimeMillis()));
    }

    /** Dev only: forgets a call, so its moment rings it again. */
    public void forgetAaaaCall(String userId, String call) {
        redis.opsForHash().delete(key(userId), "call:" + call);
    }

    /** Whether the player has stood in AAAA+'s room (field aaaaPlusSeen): the Hall of Fame shows him only then. */
    public boolean sawAaaaPlus(String userId) {
        return redis.opsForHash().hasKey(key(userId), "aaaaPlusSeen");
    }

    public void markAaaaPlusSeen(String userId) {
        redis.opsForHash().putIfAbsent(key(userId), "aaaaPlusSeen", String.valueOf(System.currentTimeMillis()));
    }

    /** Whether the player has stood in AAAA++'s room (field aaaaPlusPlusSeen): the Hall of Fame shows him only then. */
    public boolean sawAaaaPlusPlus(String userId) {
        return redis.opsForHash().hasKey(key(userId), "aaaaPlusPlusSeen");
    }

    public void markAaaaPlusPlusSeen(String userId) {
        redis.opsForHash().putIfAbsent(key(userId), "aaaaPlusPlusSeen", String.valueOf(System.currentTimeMillis()));
    }

    /** Whether the player has unlocked AAAA++ (11 AAAA+ wins). */
    public boolean aaaaPlusPlusUnlocked(String userId) {
        return redis.opsForHash().hasKey(key(userId), "aaaaPlusPlus");
    }

    public void markAaaaPlusPlusUnlocked(String userId) {
        redis.opsForHash().putIfAbsent(key(userId), "aaaaPlusPlus", String.valueOf(System.currentTimeMillis()));
    }

    public boolean konamiGift(String userId) {
        return redis.opsForHash().hasKey(key(userId), "konamiGift");
    }

    /** Marks the Konami code's gift as given (field konamiGift); false when it already was. A reset forgets it. */
    public boolean claimKonamiGift(String userId) {
        return redis.opsForHash().putIfAbsent(key(userId), "konamiGift", String.valueOf(System.currentTimeMillis()));
    }

    /** The trainer sprite key the player walks as, or null for the game's own. */
    public String sprite(String userId) {
        Object sprite = redis.opsForHash().get(key(userId), "sprite");
        return sprite == null ? null : sprite.toString();
    }

    public void saveSprite(String userId, String key) {
        redis.opsForHash().put(key(userId), "sprite", key);
    }

    /** An admin's Cable Club setting: "OPEN" or "LOCKED", or null to follow their game. */
    public String cableClub(String userId) {
        Object c = redis.opsForHash().get(key(userId), "cableClub");
        return c == null ? null : c.toString();
    }

    public void saveCableClub(String userId, String mode) {
        if (mode == null) redis.opsForHash().delete(key(userId), "cableClub");
        else redis.opsForHash().put(key(userId), "cableClub", mode);
    }

    /** The colour they walk in (a PlayerSprites.COLORS name), or null for their trainer's own. */
    public String spriteColor(String userId) {
        Object c = redis.opsForHash().get(key(userId), "spriteColor");
        return c == null ? null : c.toString();
    }

    public void saveSpriteColor(String userId, String color) {
        if (color == null) redis.opsForHash().delete(key(userId), "spriteColor");
        else redis.opsForHash().put(key(userId), "spriteColor", color);
    }

    /** The saved bindings, or null when the player never changed them. */
    public KeyBindings keys(String userId) {
        List<Object> v = redis.opsForHash().multiGet(keysKey(userId), List.of(FIELDS));
        if (v.subList(0, 8).contains(null)) return null;
        // Saved before Fast had a key: Space, unless a button already has it; "" saved means none.
        Object fast = v.get(8);
        String f = fast == null ? (v.contains(" ") ? null : " ") : fast.toString().isEmpty() ? null : fast.toString();
        // Saved before full screen had a key: F, unless another already has it.
        Object full = v.get(9);
        String u = full == null ? (v.contains("f") || "f".equals(f) ? null : "f") : full.toString().isEmpty() ? null : full.toString();
        // Saved before the chat had a key: M, unless another already has it.
        Object chat = v.get(10);
        String c = chat == null ? (v.contains("m") || "m".equals(f) || "m".equals(u) ? null : "m") : chat.toString().isEmpty() ? null : chat.toString();
        // Saved before the scoreboard, activity and chat panels had keys: 1, 2 and 3, unless another already has it.
        java.util.Set<Object> taken = new java.util.HashSet<>(v.subList(0, 8));
        taken.addAll(java.util.Arrays.asList(f, u, c));
        String s = panelKey(v.get(11), "1", taken);
        taken.add(s);
        String a = panelKey(v.get(12), "2", taken);
        taken.add(a);
        String t = panelKey(v.get(13), "3", taken);
        return new KeyBindings((String) v.get(0), (String) v.get(1), (String) v.get(2), (String) v.get(3),
                (String) v.get(4), (String) v.get(5), (String) v.get(6), (String) v.get(7), f, u, c, s, a, t);
    }

    private static String panelKey(Object saved, String fallback, java.util.Set<Object> taken) {
        if (saved != null) return saved.toString().isEmpty() ? null : saved.toString();
        return taken.contains(fallback) ? null : fallback;
    }

    public void saveKeys(String userId, KeyBindings b) {
        List<String> k = List.of(b.up(), b.down(), b.left(), b.right(), b.a(), b.b(), b.start(), b.select(),
                b.fast() == null ? "" : b.fast(), b.full() == null ? "" : b.full(),
                b.chat() == null ? "" : b.chat(), b.scores() == null ? "" : b.scores(),
                b.activity() == null ? "" : b.activity(), b.chatTab() == null ? "" : b.chatTab());
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        for (int i = 0; i < FIELDS.length; i++) fields.put((String) FIELDS[i], k.get(i));
        redis.opsForHash().putAll(keysKey(userId), fields);
    }

    private static final Object[] FIELDS = {"up", "down", "left", "right", "a", "b", "start", "select", "fast", "full", "chat", "scores", "activity", "chatTab"};

    private static String keysKey(String userId) {
        return "pibs:keys:" + userId;
    }

    private static String key(String userId) {
        return "pibs:player:" + userId;
    }
}

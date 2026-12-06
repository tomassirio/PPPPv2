package dev.pppp.service.game;

import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The weekly report's story bits, as frontend/src/lib/weekly.ts tells them (the mail and the dialog must say the
 * same): big moments, best catches, climbers, time at #1; plus play.ts's duration text and nameColor's hue. Change one
 * side, change the other (WeeklyStoryTest mirrors weekly.test.ts).
 */
public final class WeeklyStory {
    private WeeklyStory() {}

    /** Power Rating letters, best first: the order catches are ranked in. */
    public static final List<String> TIER_ORDER = List.of("S+", "S", "M", "A", "B", "C", "D", "E", "F");

    private static int rank(String tier) {
        return tier == null ? 99 : TIER_ORDER.indexOf(tier);
    }

    /** A species' dex number from its name (names: by dex number - 1), 0 when unknown. */
    public static int dexOf(String species, List<String> names) {
        for (int i = 0; i < names.size(); i++) if (species.equalsIgnoreCase(names.get(i))) return i + 1;
        return 0;
    }

    public record Catch(String species, int dex, String tier, List<String> users) {}

    /** The week's catches, best tier first (then most catchers, then dex number), only tiers up to {@code worst}. */
    public static List<Catch> bestCatches(Map<String, List<String>> catches, List<String> names, List<String> tiers,
                                          String worst) {
        return catches.entrySet().stream()
                .map(e -> {
                    int dex = dexOf(e.getKey(), names);
                    return new Catch(e.getKey(), dex, dex > 0 && dex < tiers.size() ? tiers.get(dex) : null, e.getValue());
                })
                .filter(c -> rank(c.tier()) <= rank(worst))
                .sorted(Comparator.comparingInt((Catch c) -> rank(c.tier()))
                        .thenComparingInt(c -> -c.users().size())
                        .thenComparingInt(Catch::dex))
                .toList();
    }

    /** In the order rarer kinds win the places. */
    public enum Kind { HOF, LEGENDARY, EPIC, BADGE }

    /** badge: the badge's name for BADGE moments, else null. */
    public record Moment(long at, Kind kind, String title, List<String> users, String badge) {}

    /**
     * The week's big moments, at most {@code max}, in time order: Hall of Fame entries, legendary (50 pts) and epic
     * achievements, then badges; one per thing, with everyone who got it (from the first time).
     */
    public static List<Moment> moments(List<ScoreEvent> events, int max) {
        Map<String, Moment> by = new LinkedHashMap<>();
        events.stream().sorted(Comparator.comparingLong(ScoreEvent::at)).forEach(e -> {
            List<String> who = new ArrayList<>(List.of(e.user()));
            Moment m = switch (e.type()) {
                case "HALL_OF_FAME" -> new Moment(e.at(), Kind.HOF, "entered the Hall of Fame", who, null);
                case "ACHIEVEMENT" -> new Moment(e.at(), e.points() >= 50 ? Kind.LEGENDARY : Kind.EPIC, e.detail(), who, null);
                case "BADGE" -> new Moment(e.at(), Kind.BADGE, e.detail() + " Badge", who, e.detail());
                default -> null;
            };
            if (m == null) return;
            Moment was = by.putIfAbsent(m.kind() + "|" + m.title(), m);
            if (was != null && !was.users().contains(e.user())) was.users().add(e.user());
        });
        return by.values().stream()
                .sorted(Comparator.comparingInt((Moment m) -> m.kind().ordinal())
                        .thenComparingInt(m -> -m.users().size())
                        .thenComparingLong(Moment::at))
                .limit(max)
                .sorted(Comparator.comparingLong(Moment::at))
                .toList();
    }

    public record Movers(List<WeeklyReport.Move> up, List<WeeklyReport.Move> down) {}

    /** Biggest climbers and fallers, at most n each (places gained: from - to). */
    public static Movers climbers(List<WeeklyReport.Move> moves, int n) {
        return new Movers(by(moves, 1, n), by(moves, -1, n));
    }

    private static List<WeeklyReport.Move> by(List<WeeklyReport.Move> moves, int dir, int n) {
        return moves.stream()
                .filter(m -> dir * (m.from() - m.to()) > 0)
                .sorted(Comparator.comparingInt((WeeklyReport.Move m) -> -dir * (m.from() - m.to()))
                        .thenComparingInt(WeeklyReport.Move::to))
                .limit(n)
                .toList();
    }

    public record Held(String user, long ms) {}

    /** Each Pib's time at #1 in these runs, longest first. */
    public static List<Held> timeOnTop(List<Reign> reigns) {
        Map<String, Long> t = new LinkedHashMap<>();
        for (Reign r : reigns) t.merge(r.user(), r.to() - r.from(), Long::sum);
        return t.entrySet().stream().map(e -> new Held(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong((Held h) -> -h.ms())).toList();
    }

    /** "1d 3h", "2h 5m", "5m", "under a minute" (play.ts duration). */
    public static String duration(long ms) {
        long m = ms / 60_000, d = m / 1440, h = (m % 1440) / 60, min = m % 60;
        if (d > 0) return h > 0 ? d + "d " + h + "h" : d + "d";
        if (h > 0) return min > 0 ? h + "h " + min + "m" : h + "h";
        return m > 0 ? m + "m" : "under a minute";
    }

    /**
     * nameColor's hue (chat/messages.ts): FNV-1a over the id's code points, mod 360. An astral code point counts as
     * its high surrogate, as charCodeAt(0) does in the browser.
     */
    public static int hue(String user) {
        int h = 0x811c9dc5;
        for (int cp : user.codePoints().toArray()) {
            int unit = Character.isBmpCodePoint(cp) ? cp : Character.highSurrogate(cp);
            h = (h ^ unit) * 0x01000193;
        }
        return (int) (Integer.toUnsignedLong(h) % 360);
    }
}

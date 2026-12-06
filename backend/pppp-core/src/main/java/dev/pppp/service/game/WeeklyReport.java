package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Bloodstain;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.BloodstainRepository;
import dev.pppp.model.Reign;
import dev.pppp.model.LinkEvent;
import dev.pppp.model.ScoreRow;
import dev.pppp.repository.GroupDexRepository;
import dev.pppp.repository.LinkHistoryRepository;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.repository.ReignRepository;
import java.util.LinkedHashMap;
import dev.pppp.repository.StatsRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * The weekly report the browser shows on Sundays: a snapshot taken at Sunday 10:00 Amsterdam time and served until the
 * next Sunday 10:00 (pibs:weekly:{sunday}, made by the first request after it). It covers Monday 00:00 to that
 * Sunday 10:00 of the activity
 * stream (pibs:events), the three Pibs who scored the most points in it, the week's totals and its rarest achievement;
 * players = active on any of those days (pibs:active:{date}). Since version 2 also: everyone who scored (each Pib's own
 * week), points per day (Monday first), the runs at #1 in the week (pibs:reigns, cut to it) and last week's totals,
 * players and points per Pib (from last week's kept report) to compare with. Version 3: runs at #1 before tracking
 * began are worked out from the stream (each Pib's total then = their total now less what they scored since), and so
 * is everyone's place at the start and end of the week (moves); the week's moments (badges, Hall of Fame, epic and
 * legendary achievements), catches by species, the Pibs' Pokédex firsts, link rivalries, and each Pib's days played and
 * best achievement. A kept report of an older version is made again.
 */
@Service
public class WeeklyReport {

    /** Bumped when the report gains something: a kept one of an older version is made again. */
    static final int VERSION = 3;

    /** rarest: their best achievement this week (null: none) and its points; days: days played this week. */
    public record Top(String user, int points, int caught, int badges, int achievements, int seen, int linkWins,
                      int blackouts, String rarest, int rarestPoints, int days) {}

    /** A Pib's place on the scoreboard when the week began and when it ended (1 first). */
    public record Move(String user, int from, int to) {}

    /** A species the Pibs' Pokédex got for the first time this week. */
    public record First(String species, String user, long at) {}

    /** Link battles won by each of two Pibs against the other this week, and trades between them. */
    public record Rivalry(String a, String b, int aWins, int bWins, int trades) {}

    /**
     * What the stream alone doesn't say: everyone's scoreboard total now (scoreboard order), the events after the
     * week, the Pibs' Pokédex firsts (species -> "user|at"), each Pib's link log and the days each played this week.
     */
    record Context(Map<String, Integer> totalsNow, List<ScoreEvent> after, Map<String, String> dexFirsts,
                   Map<String, List<LinkEvent>> links, Map<String, Integer> days) {
        static Context none() {
            return new Context(Map.of(), List.of(), Map.of(), Map.of(), Map.of());
        }
    }

    public record Highlight(String user, String name, int points) {}

    /** count: blackouts; for the deadliest foe, user is the foe ("Leader Whitney's Miltank", levels aside). */
    public record Count(String name, int count) {}

    /**
     * everyone: who scored or blacked out, most points first (top: its first three with points). days: points scored
     * on each day, Monday first. reigns: who was #1 when, oldest first. last*: last week's, null when there is no report.
     */
    public record Report(int version, long from, long to, List<Top> top, Map<String, Integer> totals, int players,
                         Highlight rarest, Count mostBlackouts, Count deadliest, List<Top> everyone, List<Integer> days,
                         List<Reign> reigns, Map<String, Integer> lastTotals, Integer lastPlayers,
                         Map<String, Integer> lastPoints, List<Move> moves, List<ScoreEvent> moments,
                         Map<String, List<String>> catches, List<First> dexFirsts, List<Rivalry> rivalries) {}

    private final ProgressRepository repo;
    private final StatsRepository stats;
    private final BloodstainRepository stains;
    private final ReignRepository reigns;
    private final ProgressTracker tracker;
    private final GroupDexRepository dex;
    private final LinkHistoryRepository links;

    /** pppp.weekly: the snapshot is Sunday at this time in this zone. */
    private final ZoneId zone;
    private final LocalTime at;

    public WeeklyReport(ProgressRepository repo, StatsRepository stats, BloodstainRepository stains,
                        ReignRepository reigns, ProgressTracker tracker, GroupDexRepository dex,
                        LinkHistoryRepository links, PpppProperties props) {
        this.reigns = reigns;
        this.tracker = tracker;
        this.dex = dex;
        this.links = links;
        this.zone = props.weekly().zone();
        this.at = props.weekly().at();
        this.repo = repo;
        this.stats = stats;
        this.stains = stains;
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    public Report report() {
        LocalDate sunday = lastSunday(ZonedDateTime.now(zone), at);
        String kept = stats.weekly(sunday);
        try {
            if (kept != null) {
                Report r = JSON.readValue(kept, Report.class);
                if (r.version() >= VERSION) return r;
            }
            Report r = report(sunday);
            stats.weekly(sunday, JSON.writeValueAsString(r));
            return r;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Weekly report JSON", e);
        }
    }

    /** The Sunday whose {@code at} (in now's zone) is the latest one at or before now. */
    public static LocalDate lastSunday(ZonedDateTime now, LocalTime at) {
        LocalDate sunday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        return now.isBefore(sunday.atTime(at).atZone(now.getZone())) ? sunday.minusWeeks(1) : sunday;
    }

    private Report report(LocalDate sunday) {
        LocalDate monday = sunday.minusDays(6);
        long to = sunday.atTime(at).atZone(zone).toInstant().toEpochMilli(),
                from = monday.atStartOfDay(zone).toInstant().toEpochMilli();
        // ponytail: scans the whole stream (capped at ~10,000) once a week; a late first request may miss old events.
        List<ScoreEvent> all = repo.oldestFirst();
        List<ScoreEvent> week = all.stream().filter(e -> e.at() >= from && e.at() < to).toList();
        List<java.time.LocalDate> dates = monday.datesUntil(sunday.plusDays(1)).toList();
        int players = stats.active(dates).size(); // UTC days, near enough
        Map<String, Integer> totalsNow = new LinkedHashMap<>();
        Map<String, List<LinkEvent>> logs = new HashMap<>();
        for (ScoreRow r : tracker.scoreboard()) {
            totalsNow.put(r.userId(), r.points() + r.achievementPoints());
            logs.put(r.userId(), links.all(r.userId()));
        }
        Map<String, Integer> days = new HashMap<>();
        for (java.time.LocalDate d : dates) stats.active(List.of(d)).forEach(u -> days.merge(u, 1, Integer::sum));
        Context ctx = new Context(totalsNow, all.stream().filter(e -> e.at() >= to).toList(),
                dex.all(GroupDexRepository.CAUGHT), logs, days);
        Report last = null;
        try {
            String json = stats.weekly(sunday.minusWeeks(1));
            if (json != null) last = JSON.readValue(json, Report.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            // an unreadable old report: nothing to compare with
        }
        return build(week, stains.blackouts(from, to), reigns.between(from, to), last, from, to, players, ctx);
    }

    static Report build(List<ScoreEvent> week, List<Bloodstain> blackouts, List<Reign> reigns, Report last, long from,
                        long to, int players) {
        return build(week, blackouts, reigns, last, from, to, players, Context.none());
    }

    static Report build(List<ScoreEvent> week, List<Bloodstain> blackouts, List<Reign> recorded, Report last, long from,
                        long to, int players, Context ctx) {
        Map<String, Highlight> best = new HashMap<>(); // each Pib's best achievement this week
        Map<String, int[]> by = new HashMap<>(); // user -> points, caught, badges, achievements, seen, linkWins, blackouts
        List<Integer> days = new ArrayList<>(List.of(0, 0, 0, 0, 0, 0, 0));
        Map<String, Integer> totals = new HashMap<>(Map.of("caught", 0, "seen", 0, "badges", 0, "achievements", 0,
                "linkWins", 0, "hallOfFame", 0));
        Highlight rarest = null;
        for (ScoreEvent e : week) {
            int[] s = by.computeIfAbsent(e.user(), u -> new int[7]);
            s[0] += e.points();
            // ponytail: 24 h days from Monday 00:00, so a DST change moves an hour into the next day; fine for a chart.
            int d = (int) Math.min(6, Math.max(0, (e.at() - from) / 86_400_000L));
            days.set(d, days.get(d) + e.points());
            String total = switch (e.type()) {
                case "CAUGHT" -> { s[1]++; yield "caught"; }
                case "BADGE" -> { s[2]++; yield "badges"; }
                case "ACHIEVEMENT" -> { s[3]++; yield "achievements"; }
                case "SEEN" -> { s[4]++; yield "seen"; }
                case "LINK_WIN" -> { s[5]++; yield "linkWins"; }
                case "HALL_OF_FAME" -> "hallOfFame";
                default -> null;
            };
            if (total != null) totals.merge(total, 1, Integer::sum);
            if (e.type().equals("ACHIEVEMENT") && (rarest == null || e.points() > rarest.points()))
                rarest = new Highlight(e.user(), e.detail(), e.points());
            if (e.type().equals("ACHIEVEMENT")) best.merge(e.user(), new Highlight(e.user(), e.detail(), e.points()),
                    (a, b) -> b.points() > a.points() ? b : a);
        }
        blackouts.forEach(b -> by.computeIfAbsent(b.user(), u -> new int[7])[6]++);
        List<Top> everyone = by.entrySet().stream()
                .map(x -> {
                    int[] v = x.getValue();
                    Highlight h = best.get(x.getKey());
                    return new Top(x.getKey(), v[0], v[1], v[2], v[3], v[4], v[5], v[6], h == null ? null : h.name(),
                            h == null ? 0 : h.points(), ctx.days().getOrDefault(x.getKey(), 0));
                })
                .sorted(Comparator.comparingInt(Top::points).reversed().thenComparing(Top::user))
                .toList();
        List<Top> top = everyone.stream().filter(t -> t.points() > 0).limit(3).toList();
        totals.put("blackouts", blackouts.size());
        Map<String, Integer> lastPoints = null;
        if (last != null) {
            lastPoints = new HashMap<>();
            for (Top t : last.everyone() != null ? last.everyone() : last.top()) lastPoints.put(t.user(), t.points());
        }
        // Totals at the week's end and start, worked back from now; the runs at #1 before tracking began replayed.
        Map<String, Integer> atEnd = new LinkedHashMap<>(ctx.totalsNow());
        for (ScoreEvent e : ctx.after()) atEnd.computeIfPresent(e.user(), (u, t) -> t - e.points());
        Map<String, Integer> atStart = new LinkedHashMap<>(atEnd);
        for (ScoreEvent e : week) atStart.computeIfPresent(e.user(), (u, t) -> t - e.points());
        long cut = recorded.isEmpty() ? to : recorded.get(0).from();
        List<Reign> reigns = new ArrayList<>(replay(atStart, week, from, cut));
        reigns.addAll(recorded);
        List<ScoreEvent> moments = week.stream().filter(e -> switch (e.type()) {
            case "BADGE", "HALL_OF_FAME" -> true;
            case "ACHIEVEMENT" -> e.points() >= 25;
            default -> false;
        }).toList();
        Map<String, List<String>> catches = new LinkedHashMap<>();
        week.stream().filter(e -> e.type().equals("CAUGHT")).forEach(e -> {
            List<String> who = catches.computeIfAbsent(e.detail(), k -> new ArrayList<>());
            if (!who.contains(e.user())) who.add(e.user());
        });
        List<First> firsts = new ArrayList<>();
        ctx.dexFirsts().forEach((species, v) -> {
            String[] p = v.split("\\|");
            long at = p.length > 1 ? Long.parseLong(p[1]) : 0;
            if (at >= from && at < to) firsts.add(new First(species, p[0], at));
        });
        firsts.sort(Comparator.comparingLong(First::at));
        return new Report(VERSION, from, to, top, totals, players, rarest,
                most(blackouts.stream().map(Bloodstain::user).toList()),
                most(blackouts.stream().map(b -> b.foe().replaceAll(" Lv \\d+$", "")).toList()), everyone, days,
                List.copyOf(reigns), last == null ? null : last.totals(), last == null ? null : last.players(), lastPoints,
                moves(atStart, atEnd), moments, catches, firsts, rivalries(ctx.links(), from, to));
    }

    /**
     * Who led from {@code from} to {@code cut}: the leader at the start (most points, scoreboard order on a tie), then
     * a new run whenever someone's events put them above the leader. Nobody leads with 0 points.
     */
    static List<Reign> replay(Map<String, Integer> atStart, List<ScoreEvent> week, long from, long cut) {
        List<Reign> out = new ArrayList<>();
        if (cut <= from || atStart.isEmpty()) return out;
        Map<String, Integer> t = new HashMap<>(atStart);
        String leader = atStart.entrySet().stream().max(Comparator.comparingInt(Map.Entry::getValue)).map(Map.Entry::getKey).orElseThrow();
        if (t.get(leader) <= 0) leader = null;
        long since = from;
        for (ScoreEvent e : week) {
            if (e.at() >= cut) break;
            if (!t.containsKey(e.user())) continue;
            int now = t.merge(e.user(), e.points(), Integer::sum);
            if (e.user().equals(leader) || now <= 0 || (leader != null && now <= t.get(leader))) continue;
            if (leader != null && e.at() > since) out.add(new Reign(leader, since, e.at(), false));
            leader = e.user();
            since = Math.max(e.at(), from);
        }
        if (leader != null && cut > since) out.add(new Reign(leader, since, cut, false));
        return out;
    }

    /** Places at the start and end (1 first, scoreboard order on a tie), for each Pib whose place changed. */
    static List<Move> moves(Map<String, Integer> atStart, Map<String, Integer> atEnd) {
        Map<String, Integer> before = places(atStart), after = places(atEnd);
        return after.entrySet().stream().filter(e -> !e.getValue().equals(before.get(e.getKey())))
                .map(e -> new Move(e.getKey(), before.get(e.getKey()), e.getValue())).toList();
    }

    private static Map<String, Integer> places(Map<String, Integer> totals) {
        List<String> order = new ArrayList<>(totals.keySet()); // scoreboard order breaks ties (the sort is stable)
        order.sort(Comparator.comparingInt((String u) -> totals.get(u)).reversed());
        Map<String, Integer> out = new HashMap<>();
        for (int i = 0; i < order.size(); i++) out.put(order.get(i), i + 1);
        return out;
    }

    /**
     * Each pair's link battles this week, from the winners' logs (both sides log a battle), and their trades (the larger
     * of the two sides' counts); busiest pairs first, at most 5.
     */
    static List<Rivalry> rivalries(Map<String, List<LinkEvent>> logs, long from, long to) {
        Map<List<String>, int[]> pairs = new HashMap<>(); // [a, b] sorted -> aWins, bWins, a's trades, b's trades
        logs.forEach((user, log) -> {
            for (LinkEvent e : log) {
                if (e.partner() == null || e.at() < from || e.at() >= to) continue;
                List<String> key = user.compareTo(e.partner()) < 0 ? List.of(user, e.partner()) : List.of(e.partner(), user);
                int side = key.get(0).equals(user) ? 0 : 1;
                int[] v = pairs.computeIfAbsent(key, k -> new int[4]);
                if (e.kind().equals("BATTLE") && "WIN".equals(e.result())) v[side]++;
                if (e.kind().equals("TRADE")) v[2 + side]++;
            }
        });
        return pairs.entrySet().stream()
                .map(x -> new Rivalry(x.getKey().get(0), x.getKey().get(1), x.getValue()[0], x.getValue()[1],
                        Math.max(x.getValue()[2], x.getValue()[3])))
                .filter(r -> r.aWins() + r.bWins() + r.trades() > 0)
                .sorted(Comparator.comparingInt((Rivalry r) -> r.aWins() + r.bWins() + r.trades()).reversed())
                .limit(5).toList();
    }

    /** The most frequent name and how often (ties: alphabetical), or null for none. */
    private static Count most(List<String> names) {
        Map<String, Integer> n = new HashMap<>();
        names.forEach(x -> n.merge(x, 1, Integer::sum));
        return n.entrySet().stream()
                .min(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .map(e -> new Count(e.getKey(), e.getValue())).orElse(null);
    }
}

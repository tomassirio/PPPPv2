package dev.pppp.service.game;

import dev.pppp.model.Bloodstain;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.BloodstainRepository;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.repository.StatsRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * The weekly report the browser shows on Sundays: this week (Monday 00:00 Amsterdam time to now) of the activity
 * stream (pibs:events), the three Pibs who scored the most points in it, the week's totals and its rarest achievement;
 * players = active on any of those days (pibs:active:{date}).
 */
@Service
public class WeeklyReport {
    static final ZoneId AMSTERDAM = ZoneId.of("Europe/Amsterdam");

    public record Top(String user, int points, int caught, int badges, int achievements) {}

    public record Highlight(String user, String name, int points) {}

    /** count: blackouts; for the deadliest foe, user is the foe ("Leader Whitney's Miltank", levels aside). */
    public record Count(String name, int count) {}

    public record Report(long from, long to, List<Top> top, Map<String, Integer> totals, int players, Highlight rarest,
                         Count mostBlackouts, Count deadliest) {}

    private final ProgressRepository repo;
    private final StatsRepository stats;
    private final BloodstainRepository stains;

    public WeeklyReport(ProgressRepository repo, StatsRepository stats, BloodstainRepository stains) {
        this.repo = repo;
        this.stats = stats;
        this.stains = stains;
    }

    public Report report() {
        LocalDate monday = LocalDate.now(AMSTERDAM).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        long to = System.currentTimeMillis(), from = monday.atStartOfDay(AMSTERDAM).toInstant().toEpochMilli();
        // ponytail: scans the whole stream (capped at ~10,000) per request; once a Sunday per player, cache if that shows.
        List<ScoreEvent> week = repo.oldestFirst().stream().filter(e -> e.at() >= from).toList();
        LocalDate today = LocalDate.now(ZoneOffset.UTC); // the active sets are by UTC day
        int players = stats.active(monday.datesUntil((today.isBefore(monday) ? monday : today).plusDays(1)).toList()).size();
        return build(week, stains.blackouts(from, to), from, to, players);
    }

    static Report build(List<ScoreEvent> week, List<Bloodstain> blackouts, long from, long to, int players) {
        Map<String, int[]> by = new HashMap<>(); // user -> points, caught, badges, achievements
        Map<String, Integer> totals = new HashMap<>(Map.of("caught", 0, "seen", 0, "badges", 0, "achievements", 0,
                "linkWins", 0, "hallOfFame", 0));
        Highlight rarest = null;
        for (ScoreEvent e : week) {
            int[] s = by.computeIfAbsent(e.user(), u -> new int[4]);
            s[0] += e.points();
            String total = switch (e.type()) {
                case "CAUGHT" -> { s[1]++; yield "caught"; }
                case "BADGE" -> { s[2]++; yield "badges"; }
                case "ACHIEVEMENT" -> { s[3]++; yield "achievements"; }
                case "SEEN" -> "seen";
                case "LINK_WIN" -> "linkWins";
                case "HALL_OF_FAME" -> "hallOfFame";
                default -> null;
            };
            if (total != null) totals.merge(total, 1, Integer::sum);
            if (e.type().equals("ACHIEVEMENT") && (rarest == null || e.points() > rarest.points()))
                rarest = new Highlight(e.user(), e.detail(), e.points());
        }
        List<Top> top = by.entrySet().stream()
                .filter(x -> x.getValue()[0] > 0)
                .map(x -> new Top(x.getKey(), x.getValue()[0], x.getValue()[1], x.getValue()[2], x.getValue()[3]))
                .sorted(Comparator.comparingInt(Top::points).reversed().thenComparing(Top::user))
                .limit(3).toList();
        totals.put("blackouts", blackouts.size());
        return new Report(from, to, top, totals, players, rarest,
                most(blackouts.stream().map(Bloodstain::user).toList()),
                most(blackouts.stream().map(b -> b.foe().replaceAll(" Lv \\d+$", "")).toList()));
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

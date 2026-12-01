package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Bloodstain;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.BloodstainRepository;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.repository.StatsRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * The weekly report the browser shows on Sundays: a snapshot taken at Sunday 10:00 Amsterdam time and served until the
 * next Sunday 10:00 (pibs:weekly:{sunday}, made by the first request after it). It covers Monday 00:00 to that
 * Sunday 10:00 of the activity
 * stream (pibs:events), the three Pibs who scored the most points in it, the week's totals and its rarest achievement;
 * players = active on any of those days (pibs:active:{date}).
 */
@Service
public class WeeklyReport {

    public record Top(String user, int points, int caught, int badges, int achievements) {}

    public record Highlight(String user, String name, int points) {}

    /** count: blackouts; for the deadliest foe, user is the foe ("Leader Whitney's Miltank", levels aside). */
    public record Count(String name, int count) {}

    public record Report(long from, long to, List<Top> top, Map<String, Integer> totals, int players, Highlight rarest,
                         Count mostBlackouts, Count deadliest) {}

    private final ProgressRepository repo;
    private final StatsRepository stats;
    private final BloodstainRepository stains;

    /** pppp.weekly: the snapshot is Sunday at this time in this zone. */
    private final ZoneId zone;
    private final LocalTime at;

    public WeeklyReport(ProgressRepository repo, StatsRepository stats, BloodstainRepository stains, PpppProperties props) {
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
            if (kept != null) return JSON.readValue(kept, Report.class);
            Report r = report(sunday);
            stats.weekly(sunday, JSON.writeValueAsString(r));
            return r;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Weekly report JSON", e);
        }
    }

    /** The Sunday whose {@code at} (in now's zone) is the latest one at or before now. */
    static LocalDate lastSunday(ZonedDateTime now, LocalTime at) {
        LocalDate sunday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        return now.isBefore(sunday.atTime(at).atZone(now.getZone())) ? sunday.minusWeeks(1) : sunday;
    }

    private Report report(LocalDate sunday) {
        LocalDate monday = sunday.minusDays(6);
        long to = sunday.atTime(at).atZone(zone).toInstant().toEpochMilli(),
                from = monday.atStartOfDay(zone).toInstant().toEpochMilli();
        // ponytail: scans the whole stream (capped at ~10,000) once a week; a late first request may miss old events.
        List<ScoreEvent> week = repo.oldestFirst().stream().filter(e -> e.at() >= from && e.at() < to).toList();
        int players = stats.active(monday.datesUntil(sunday.plusDays(1)).toList()).size(); // UTC days, near enough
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

package dev.pppp.service.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.pppp.model.ScoreEvent;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeeklyReportTest {
    @Test
    void ranksByPointsAndCountsTheWeek() throws Exception {
        var r = WeeklyReport.build(List.of(
                new ScoreEvent("a", "CAUGHT", "Pidgey", 5, 1),
                new ScoreEvent("b", "BADGE", "Zephyr", 50, 2),
                new ScoreEvent("c", "ACHIEVEMENT", "Plugged In", 3, 3),
                new ScoreEvent("c", "ACHIEVEMENT", "Champion", 25, 4),
                new ScoreEvent("d", "SEEN", "Rattata", 1, 5),
                new ScoreEvent("e", "TITLE", "Rookie (F)", 0, 6)), List.of(
                new dev.pppp.model.Bloodstain("1", "a", "m", 0, 0, "Leader Whitney's Miltank Lv 20", 1),
                new dev.pppp.model.Bloodstain("2", "a", "m", 0, 0, "Leader Whitney's Miltank Lv 19", 2),
                new dev.pppp.model.Bloodstain("3", "b", "m", 0, 0, "a wild Geodude Lv 7", 3)), 0, 10, 4);
        assertEquals(List.of("b", "c", "a"), r.top().stream().map(WeeklyReport.Top::user).toList());
        assertEquals(2, r.top().get(1).achievements());
        assertEquals(1, r.totals().get("caught"));
        assertEquals(2, r.totals().get("achievements"));
        assertEquals("Champion", r.rarest().name());
        assertEquals(4, r.players());
        assertEquals(3, r.totals().get("blackouts"));
        assertEquals(new WeeklyReport.Count("a", 2), r.mostBlackouts());
        assertEquals(new WeeklyReport.Count("Leader Whitney's Miltank", 2), r.deadliest());
        var json = new com.fasterxml.jackson.databind.ObjectMapper(); // kept in Redis as JSON
        assertEquals(r, json.readValue(json.writeValueAsString(r), WeeklyReport.Report.class));
    }

    @Test
    void theSnapshotIsSundayAtTen() {
        var z = ZoneId.of("Europe/Amsterdam");
        var ten = LocalTime.of(10, 0);
        assertEquals(java.time.LocalDate.of(2026, 11, 22),
                WeeklyReport.lastSunday(ZonedDateTime.of(2026, 11, 29, 9, 59, 0, 0, z), ten));
        assertEquals(java.time.LocalDate.of(2026, 11, 29),
                WeeklyReport.lastSunday(ZonedDateTime.of(2026, 11, 29, 10, 0, 0, 0, z), ten));
        assertEquals(java.time.LocalDate.of(2026, 11, 29),
                WeeklyReport.lastSunday(ZonedDateTime.of(2026, 12, 5, 23, 0, 0, 0, z), ten));
    }
}

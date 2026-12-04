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
                new dev.pppp.model.Bloodstain("3", "b", "m", 0, 0, "a wild Geodude Lv 7", 3)),
                List.of(new dev.pppp.model.Reign("b", 0, 7, false), new dev.pppp.model.Reign("c", 7, 10, true)),
                null, 0, 10, 4);
        assertEquals(List.of("b", "c", "a"), r.top().stream().map(WeeklyReport.Top::user).toList());
        assertEquals(2, r.top().get(1).achievements());
        assertEquals(1, r.totals().get("caught"));
        assertEquals(2, r.totals().get("achievements"));
        assertEquals("Champion", r.rarest().name());
        assertEquals(4, r.players());
        assertEquals(3, r.totals().get("blackouts"));
        assertEquals(new WeeklyReport.Count("a", 2), r.mostBlackouts());
        assertEquals(new WeeklyReport.Count("Leader Whitney's Miltank", 2), r.deadliest());
        assertEquals(List.of(84, 0, 0, 0, 0, 0, 0), r.days());
        assertEquals(List.of("b", "c", "a", "d", "e"), r.everyone().stream().map(WeeklyReport.Top::user).toList());
        assertEquals(2, r.everyone().get(2).blackouts());
        assertEquals(1, r.everyone().get(3).seen());
        assertEquals(2, r.reigns().size());
        assertEquals(null, r.lastTotals());
        var next = WeeklyReport.build(List.of(new ScoreEvent("a", "CAUGHT", "Pidgey", 5, 86_400_000L * 2 + 20)),
                List.of(), List.of(), r, 20, 30, 1);
        assertEquals(List.of(0, 0, 5, 0, 0, 0, 0), next.days());
        assertEquals(4, next.lastPlayers());
        assertEquals(5, next.lastPoints().get("a"));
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

    @Test
    void whoLedIsWorkedOutFromTheStreamUntilTrackingBegan() {
        var start = new java.util.LinkedHashMap<String, Integer>();
        start.put("a", 100);
        start.put("b", 90);
        start.put("c", 0);
        var week = List.of(new ScoreEvent("b", "CAUGHT", "Pidgey", 5, 20), // 95: still behind
                new ScoreEvent("b", "BADGE", "Zephyr", 50, 30), // 145: b leads
                new ScoreEvent("a", "ACHIEVEMENT", "X", 50, 60), // 150: a again
                new ScoreEvent("c", "SEEN", "Rattata", 1, 70));
        assertEquals(List.of(new dev.pppp.model.Reign("a", 10, 30, false), new dev.pppp.model.Reign("b", 30, 60, false),
                new dev.pppp.model.Reign("a", 60, 100, false)), WeeklyReport.replay(start, week, 10, 100));
        assertEquals(List.of(new dev.pppp.model.Reign("a", 10, 25, false)), WeeklyReport.replay(start, week, 10, 25)); // tracked from 25
        var end = new java.util.LinkedHashMap<>(start);
        end.put("c", 200);
        assertEquals(List.of(new WeeklyReport.Move("c", 3, 1), new WeeklyReport.Move("a", 1, 2), new WeeklyReport.Move("b", 2, 3)),
                WeeklyReport.moves(start, end).stream().sorted(java.util.Comparator.comparingInt(WeeklyReport.Move::to)).toList());
    }

    @Test
    void rivalriesCountEachBattleOnceAndTradesOnce() {
        var win = new dev.pppp.model.LinkEvent("BATTLE", 5, "b", "WIN", null, null, null, null);
        var loss = new dev.pppp.model.LinkEvent("BATTLE", 5, "a", "LOSS", null, null, null, null);
        var tradeA = new dev.pppp.model.LinkEvent("TRADE", 6, "b", null, null, null, null, null);
        var tradeB = new dev.pppp.model.LinkEvent("TRADE", 6, "a", null, null, null, null, null);
        var old = new dev.pppp.model.LinkEvent("BATTLE", 500, "b", "WIN", null, null, null, null);
        var r = WeeklyReport.rivalries(java.util.Map.of("a", List.of(win, win, tradeA, old), "b", List.of(loss, loss, tradeB)), 0, 100);
        assertEquals(List.of(new WeeklyReport.Rivalry("a", "b", 2, 0, 1)), r);
    }
}

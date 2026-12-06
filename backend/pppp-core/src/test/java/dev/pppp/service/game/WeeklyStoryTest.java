package dev.pppp.service.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeeklyStoryTest {
    static ScoreEvent ev(String user, String type, String detail, int points, long at) {
        return new ScoreEvent(user, type, detail, points, at);
    }

    @Test
    void picksTheBigMomentsRarestFirstShownInTimeOrder() {
        List<WeeklyStory.Moment> m = WeeklyStory.moments(List.of(
                ev("a", "BADGE", "Plain", 50, 5),
                ev("b", "BADGE", "Plain", 50, 6),
                ev("a", "ACHIEVEMENT", "Champion", 25, 7),
                ev("c", "HALL_OF_FAME", "", 100, 9),
                ev("c", "BADGE", "Zephyr", 50, 1),
                ev("a", "ACHIEVEMENT", "Champion", 25, 8)), 3);
        assertEquals(List.of(
                List.of("BADGE", "Plain Badge", List.of("a", "b")),
                List.of("EPIC", "Champion", List.of("a")),
                List.of("HOF", "entered the Hall of Fame", List.of("c"))),
                m.stream().map(x -> List.<Object>of(x.kind().name(), x.title(), x.users())).toList());
    }

    @Test
    void ranksCatchesByTier() {
        List<String> names = List.of("Bulbasaur", "Mewtwo", "Pidgey");
        List<String> tiers = Arrays.asList(null, "C", "S+", "F");
        Map<String, List<String>> catches = new LinkedHashMap<>();
        catches.put("Pidgey", List.of("a"));
        catches.put("Mewtwo", List.of("b"));
        catches.put("Bulbasaur", List.of("a", "b"));
        assertEquals(List.of("Mewtwo", "Bulbasaur"),
                WeeklyStory.bestCatches(catches, names, tiers, "C").stream().map(WeeklyStory.Catch::species).toList());
    }

    @Test
    void findsClimbersFallersAndTimeOnTop() {
        WeeklyStory.Movers c = WeeklyStory.climbers(List.of(
                new WeeklyReport.Move("a", 10, 2), new WeeklyReport.Move("b", 2, 3), new WeeklyReport.Move("c", 5, 4)), 3);
        assertEquals(List.of("a", "c"), c.up().stream().map(WeeklyReport.Move::user).toList());
        assertEquals(List.of("b"), c.down().stream().map(WeeklyReport.Move::user).toList());
        assertEquals(List.of(new WeeklyStory.Held("a", 7), new WeeklyStory.Held("b", 2)),
                WeeklyStory.timeOnTop(List.of(new Reign("a", 0, 5, false), new Reign("b", 5, 7, false), new Reign("a", 7, 9, false))));
    }

    @Test
    void writesDurationsAsThePageDoes() {
        assertEquals("under a minute", WeeklyStory.duration(59_000));
        assertEquals("5m", WeeklyStory.duration(5 * 60_000));
        assertEquals("2h", WeeklyStory.duration(2 * 3_600_000));
        assertEquals("2h 5m", WeeklyStory.duration(2 * 3_600_000 + 5 * 60_000));
        assertEquals("1d 3h", WeeklyStory.duration(27 * 3_600_000L));
        assertEquals("3d", WeeklyStory.duration(3 * 86_400_000L));
    }

    @Test
    void hueMatchesTheBrowsersNameColor() {
        // FNV-1a over UTF-16 units, as nameColor in chat/messages.ts: same user, same colour everywhere.
        int h = 0x811c9dc5;
        for (char ch : "pib@x.y".toCharArray()) h = (h ^ ch) * 0x01000193;
        assertEquals((int) (Integer.toUnsignedLong(h) % 360), WeeklyStory.hue("pib@x.y"));
    }
}

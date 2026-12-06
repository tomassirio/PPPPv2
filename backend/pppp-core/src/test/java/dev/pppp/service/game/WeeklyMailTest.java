package dev.pppp.service.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class WeeklyMailTest {
    static final long DAY = 86_400_000L;
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};

    static WeeklyReport.Top top(String user, int points, int days) {
        return new WeeklyReport.Top(user, points, 2, 1, 1, 3, 0, 0, "Champion", 25, days);
    }

    static WeeklyReport.Report report() {
        long from = 0, to = 6 * DAY + 10 * 3_600_000L;
        return new WeeklyReport.Report(3, from, to,
                List.of(top("a@x.y", 300, 7), top("b@x.y", 200, 5), top("c@x.y", 100, 2)),
                Map.of("caught", 9, "seen", 20, "badges", 2, "achievements", 4, "linkWins", 1, "hallOfFame", 0, "blackouts", 3),
                5, new WeeklyReport.Highlight("a@x.y", "Champion", 25),
                new WeeklyReport.Count("b@x.y", 2), new WeeklyReport.Count("<script>", 2),
                List.of(top("a@x.y", 300, 7), top("b@x.y", 200, 5), top("c@x.y", 100, 2), top("<script>@x.y", 0, 1)),
                List.of(10, 0, 50, 300, 20, 120, 100),
                List.of(new Reign("a@x.y", 0, 3 * DAY, false), new Reign("b@x.y", 3 * DAY, to, true)),
                Map.of("caught", 4), 4, Map.of("a@x.y", 200),
                List.of(new WeeklyReport.Move("c@x.y", 5, 3), new WeeklyReport.Move("b@x.y", 1, 2)),
                List.of(new ScoreEvent("a@x.y", "BADGE", "Zephyr", 50, DAY), new ScoreEvent("b@x.y", "BADGE", "Boulder", 50, 2 * DAY),
                        new ScoreEvent("a@x.y", "ACHIEVEMENT", "<img src=x onerror=alert(1)>", 25, 3 * DAY)),
                Map.of("Pikachu", List.of("a@x.y"), "Mewtwo", List.of("b@x.y")),
                List.of(new WeeklyReport.First("Pikachu", "a@x.y", DAY)),
                List.of(new WeeklyReport.Rivalry("a@x.y", "b@x.y", 2, 1, 1)));
    }

    static WeeklyMail.Sources sources() {
        List<String> species = new ArrayList<>();
        for (int i = 1; i <= 251; i++) species.add("Mon" + i);
        species.set(24, "Pikachu");
        species.set(149, "Mewtwo");
        List<String> tiers = new ArrayList<>(Arrays.asList(new String[252]));
        tiers.set(25, "B");
        tiers.set(150, "S+");
        return new WeeklyMail.Sources(u -> u.equals("a@x.y") ? "Ash & Co" : u.equals("b@x.y") ? "<b>\"x\"</b>" : u.substring(0, u.indexOf('@')),
                u -> null, species, tiers, dex -> PNG, i -> PNG);
    }

    final WeeklyMail mail = new WeeklyMail(PpppProperties.defaults(List.of(), Path.of(".")).brand(),
            ZoneId.of("Europe/Amsterdam"), "https://pppp-v2.tomassir.io/");

    @Test
    void tellsTheWholeWeek() {
        WeeklyMail.Mail m = mail.build(report(), "c@x.y", sources(), "https://u/x");
        for (String heading : List.of("Pibs of the week", "King of the hill", "Your week", "Climbers &amp; fallers",
                "Big moments", "Best catches", "for the Pibs' Pokédex", "Rivalries", "Busiest: Thursday", "3 blackouts"))
            assertTrue(m.html().contains(heading), heading);
        assertTrue(m.subject().startsWith("PPPPv2 weekly: "), m.subject());
        assertTrue(m.html().contains("#3 of 3 this week"), "the reader's place");
        assertTrue(m.html().contains("▲2 from #5"), "the reader's move");
        assertTrue(m.html().contains("https://pppp-v2.tomassir.io/play?weekly"));
        assertTrue(m.html().contains("https://u/x"));
    }

    @Test
    void escapesWhatPlayersWrote() {
        String html = mail.build(report(), "a@x.y", sources(), "https://u/x").html();
        assertTrue(html.contains("Ash &amp; Co"));
        assertTrue(html.contains("&lt;b&gt;&quot;x&quot;&lt;/b&gt;"), "display name");
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"), "moment title");
        assertTrue(html.contains("&lt;script&gt;"), "deadliest foe");
        for (String raw : List.of("<b>\"x\"</b>", "<img src=x", "<script>")) assertFalse(html.contains(raw), raw);
    }

    @Test
    void coloursAreHexForOutlook() {
        String html = mail.build(report(), "a@x.y", sources(), "https://u/x").html();
        assertFalse(html.contains("hsl("));
        assertTrue(Pattern.compile("background:#[0-9a-f]{6};height:14px").matcher(html).find(), "King of the hill strip");
    }

    @Test
    void subjectHasNoLineBreaks() {
        WeeklyMail.Sources s = sources();
        WeeklyMail.Sources evil = new WeeklyMail.Sources(u -> "Ash\r\nBcc: x@y.z", s.picture(), s.species(), s.tiers(), s.icon(), s.badge());
        String subject = mail.build(report(), "a@x.y", evil, "https://u/x").subject();
        assertFalse(subject.contains("\r") || subject.contains("\n"), subject);
        assertTrue(subject.contains("Ash Bcc: x@y.z"), subject);
    }

    @Test
    void everyPictureIsAttached() {
        WeeklyMail.Mail m = mail.build(report(), "a@x.y", sources(), "https://u/x");
        Matcher cid = Pattern.compile("cid:([a-z0-9-]+)").matcher(m.html());
        int n = 0;
        while (cid.find()) {
            assertTrue(m.images().containsKey(cid.group(1)), cid.group(1));
            n++;
        }
        assertTrue(n > 0);
        assertTrue(m.images().containsKey("badge-0"), "Zephyr from the ROM");
        assertFalse(m.images().keySet().stream().anyMatch(k -> k.startsWith("badge-") && !k.equals("badge-0")),
                "Kanto badges have no ROM art");
    }

    @Test
    void aQuietWeekStillMakesAMail() {
        WeeklyReport.Report quiet = new WeeklyReport.Report(3, 0, DAY, List.of(), Map.of(), 0, null, null, null,
                List.of(), List.of(0, 0, 0, 0, 0, 0, 0), List.of(), null, null, null, List.of(), List.of(), Map.of(),
                List.of(), List.of());
        WeeklyMail.Mail m = mail.build(quiet, "a@x.y", sources(), "https://u/x");
        assertTrue(m.html().contains("A quiet week"));
        assertTrue(m.html().contains("Nobody blacked out"));
        assertEquals(Map.of(), m.images());
    }
}

package dev.pppp.controller;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.HallOfFameEntry;
import dev.pppp.model.PlayerAchievements;
import dev.pppp.model.PlayerProfile;
import dev.pppp.model.ScoreEvent;
import dev.pppp.model.ScoreRow;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.game.AaaaPlus;
import dev.pppp.service.game.AaaaPlusPlus;
import dev.pppp.service.game.EndOfService;
import dev.pppp.service.game.ProgressTracker;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Everyone's Trainer Score, achievements and progress, and the shared activity feed. Public among players by design. */
@RestController
@RequestMapping("/api/v1")
class ScoreboardController {
    private final ProgressTracker tracker;

    private final dev.pppp.repository.RankRepository ranks;

    private final dev.pppp.service.game.WeeklyReport weekly;

    private final dev.pppp.service.FeedReactions reactions;

    /** The name Mt. Silver's trainer goes by (pppp.rom.aaaa.name), told only to those who beat him. */
    private final String aaaa;

    private final dev.pppp.repository.PlayerRepository players;

    private final EndOfService endOfService;

    record FeedReact(String id, String reaction) {}

    /**
     * rival: "Red", or the real name for a viewer holding the-silent-summit. plus: the viewer has seen AAAA+ (stood in
     * his room, or beat him); until then his wins are left out and his tab hidden: no spoilers.
     */
    record HallOfFame(String rival, List<HallOfFameEntry> entries, boolean plus, boolean plusPlus) {}

    ScoreboardController(ProgressTracker tracker, dev.pppp.repository.RankRepository ranks,
                         dev.pppp.service.game.WeeklyReport weekly, dev.pppp.service.FeedReactions reactions,
                         PpppProperties props, dev.pppp.repository.PlayerRepository players,
                         EndOfService endOfService) {
        this.endOfService = endOfService;
        this.tracker = tracker;
        this.players = players;
        this.aaaa = props.rom().aaaa().name();
        this.reactions = reactions;
        this.ranks = ranks;
        this.weekly = weekly;
    }

    /** This week (from Monday, Amsterdam time): the top 3 by points scored, the totals, active players, the rarest achievement (Sundays' report). */
    @GetMapping("/weekly")
    dev.pppp.service.game.WeeklyReport.Report weekly() {
        return weekly.report();
    }

    /** Each player's rank when today began (UTC): the scoreboard's up / down arrows compare with it. */
    @GetMapping("/scoreboard/baseline")
    java.util.Map<String, Integer> baseline() {
        return ranks.today(tracker.scoreboard().stream().map(dev.pppp.model.ScoreRow::userId).toList());
    }

    /** Every Elite Four and Mt. Silver win, newest first; Mt. Silver's trainer is Red until the viewer beat him. */
    @GetMapping("/hall-of-fame")
    HallOfFame hallOfFame(Authentication auth) {
        String me = CurrentUser.id(auth);
        boolean plusPlus = sawAaaaPlusPlus(me), plus = sawAaaaPlus(me), beat = plus || tracker.has(me, "the-silent-summit");
        List<HallOfFameEntry> entries = tracker.hallOfFame().stream()
                .filter(e -> (plus || !HallOfFameEntry.AAAA_PLUS.equals(e.kind()))
                        && (plusPlus || !HallOfFameEntry.AAAA_PLUS_PLUS.equals(e.kind()))).toList();
        return new HallOfFame(beat ? aaaa : "Red", entries, plus, plusPlus);
    }

    private boolean sawAaaaPlus(String userId) {
        // each comes after the one before: who knows AAAA++ knows AAAA+ (and who knows him knows AAAA)
        return players.sawAaaaPlus(userId) || tracker.has(userId, "aaaa-plus") || sawAaaaPlusPlus(userId);
    }

    private boolean sawAaaaPlusPlus(String userId) {
        return players.sawAaaaPlusPlus(userId) || players.aaaaPlusPlusUnlocked(userId)
                || tracker.has(userId, "aaaa-plus-all") || tracker.has(userId, "aaaa-plus-plus");
    }

    /** The Hall of Fame tabs' trainers: Lance (CHAMPION, $10) and Red ($3F), as PlayerPic names their classes. */
    private static final Map<String, Integer> HALL_PICS = Map.of("lance", 0x10, "red", 0x3F);

    /** Lance's, Red's, AAAA+'s or AAAA++'s trainer picture from the viewer's own cartridge. */
    @GetMapping("/hall-of-fame/{who}.png")
    ResponseEntity<byte[]> hallPic(@PathVariable String who, Authentication auth) {
        boolean plus = "aaaa-plus".equals(who); // AAAA+: Red with his colours inverted, as he fights
        boolean plusPlus = "aaaa-plus-plus".equals(who); // AAAA++: a strip of him collapsing (AaaaPlusPlus.glitched)
        if (plus && !sawAaaaPlus(CurrentUser.id(auth))) return ResponseEntity.notFound().build();
        if (plusPlus && !sawAaaaPlusPlus(CurrentUser.id(auth))) return ResponseEntity.notFound().build();
        Integer trainerClass = HALL_PICS.get(plus || plusPlus ? "red" : who);
        byte[] png = trainerClass == null ? null : tracker.trainerPic(CurrentUser.id(auth), trainerClass);
        if (plus && png != null) png = AaaaPlus.inverted(png);
        if (plusPlus && png != null) png = AaaaPlusPlus.glitched(png);
        if (png == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate()).body(png);
    }

    /** Ranked: best Trainer Score first, then achievement points. */
    @GetMapping("/scoreboard")
    List<ScoreRow> scoreboard() {
        return tracker.scoreboard();
    }

    /** The standings when the season ended (EndOfService); 204 until then. */
    @GetMapping("/scoreboard/final")
    ResponseEntity<EndOfService.Final> finalStandings() {
        EndOfService.Final f = endOfService.standings();
        return f == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(f);
    }

    /** Newest first. */
    @GetMapping("/activity")
    List<ScoreEvent> activity(@RequestParam(defaultValue = "20") int limit) {
        return tracker.activity(limit);
    }

    /** The newest entries' reactions: entry id (at|user|type|detail) -> reaction -> user ids; entries without any left out. */
    @GetMapping("/activity/reactions")
    java.util.Map<String, java.util.Map<String, List<String>>> feedReactions(@RequestParam(defaultValue = "50") int limit) {
        return reactions.recent(limit);
    }

    /** Your one reaction to an entry (the same again takes it back); returns its reactions. */
    @org.springframework.web.bind.annotation.PostMapping("/activity/reactions")
    java.util.Map<String, List<String>> feedReact(@org.springframework.web.bind.annotation.RequestBody FeedReact body,
                                                  org.springframework.security.core.Authentication auth) {
        return reactions.react(dev.pppp.security.CurrentUser.id(auth), body.id(), body.reaction());
    }

    /** The caller's Trainer Score and the achievement catalogue with their unlocks. */
    @GetMapping("/achievements")
    PlayerAchievements achievements(Authentication auth) {
        return tracker.achievements(CurrentUser.id(auth));
    }

    /** The same for another player on the scoreboard; 404 for anyone else. */
    @GetMapping("/players/{userId}/achievements")
    PlayerAchievements achievementsOf(@PathVariable String userId) {
        return tracker.achievementsOf(userId.toLowerCase(Locale.ROOT));
    }

    /** Where a Pib is on the Pokégear town map (the location's hover); 204 when off the map. */
    @GetMapping("/players/{userId}/pin")
    ResponseEntity<dev.pppp.model.MapPin> pin(@PathVariable String userId) {
        var pin = tracker.pin(userId.toLowerCase(Locale.ROOT));
        return pin == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(pin);
    }

    /** A Pib's page: scoreboard row, party, achievements with progress, stats, newest activity; 404 for anyone else. */
    @GetMapping("/players/{userId}/profile")
    PlayerProfile profile(@PathVariable String userId, Authentication auth) {
        return tracker.playerProfile(userId.toLowerCase(Locale.ROOT), CurrentUser.id(auth));
    }

    /** The badges' Gym Leaders and their teams, from that Pib's own cartridge (Crystal's differ from Gold/Silver's). */
    @GetMapping("/players/{userId}/leaders")
    List<dev.pppp.model.GymLeader> leaders(@PathVariable String userId) {
        return tracker.leaders(userId.toLowerCase(Locale.ROOT));
    }

    @GetMapping("/players/{userId}/leaders/{trainerClass}.png")
    ResponseEntity<byte[]> leaderPic(@PathVariable String userId, @PathVariable int trainerClass) {
        byte[] png = tracker.leaderPic(userId.toLowerCase(Locale.ROOT), trainerClass);
        if (png == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.IMAGE_PNG)
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(7)).cachePrivate()).body(png);
    }

    /** A Pib's link history, newest first: battles (result, both teams), trades and Wonder Trades (the last 200). */
    @GetMapping("/players/{userId}/link-history")
    java.util.List<dev.pppp.model.LinkEvent> linkHistory(@PathVariable String userId) {
        return tracker.linkHistory(userId.toLowerCase(Locale.ROOT));
    }
}

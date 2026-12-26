package dev.pppp.security;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.ScoreEvent;
import dev.pppp.service.game.ProgressTracker;
import dev.pppp.service.worker.ConsoleRouter;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local development only: GET /dev/login?email=x signs in as x with no password, as a player (and admin
 * when listed in pppp.admins); GET /dev/nudge re-reads a player's scoreboard data from Redis after a hand edit and
 * can post a feed entry, so the live updates (SCOREBOARD_CHANGED, PROGRESS) can be watched. Exists only when
 * pppp.dev-login=true; never set that on a reachable host.
 */
@RestController
@ConditionalOnProperty(name = "pppp.dev-login", havingValue = "true")
class DevLoginController {
    private final PpppProperties props;
    private final ProgressTracker tracker;
    private final ApplicationEventPublisher events;
    private final StringRedisTemplate redis;
    private final ConsoleRouter consoles;

    DevLoginController(PpppProperties props, ProgressTracker tracker, ApplicationEventPublisher events,
                       StringRedisTemplate redis, ConsoleRouter consoles) {
        this.consoles = consoles;
        this.props = props;
        this.tracker = tracker;
        this.events = events;
        this.redis = redis;
    }

    /** Sends a player's running, free console to a map tile (pret map constant, x/y as warp_event counts them). */
    @GetMapping("/dev/warp")
    String warp(@RequestParam String user, @RequestParam String map, @RequestParam int x, @RequestParam int y) {
        String why = (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.teleport", Map.of("map", map, "x", x, "y", y));
        return why == null ? "ok" : why;
    }

    /**
     * AAAA+ locally: marks the player as having beaten AAAA (pibs:player call:beaten), turns AAAA+ on in their running
     * console and sends them to the tile below Red on Mt. Silver. Pair with /dev/mon for a Lv 100 party.
     */
    @GetMapping("/dev/aaaa")
    String aaaa(@RequestParam String user) {
        String id = user.toLowerCase(Locale.ROOT);
        redis.opsForHash().putIfAbsent("pibs:player:" + id, "call:beaten", Long.toString(System.currentTimeMillis()));
        String why = (String) consoles.call(id, "dev.aaaaPlus", null);
        return why == null ? "ok: walk up and press A" : why;
    }

    /** AAAA++ locally: unlocks AAAA++ for the player, turns it on in their running console, and warps below Red. */
    @GetMapping("/dev/aaaa-pp")
    String aaaaPlusPlus(@RequestParam String user) {
        String id = user.toLowerCase(Locale.ROOT);
        redis.opsForHash().putIfAbsent("pibs:player:" + id, "call:beaten", Long.toString(System.currentTimeMillis()));
        redis.opsForHash().putIfAbsent("pibs:player:" + id, "aaaaPlusPlus", Long.toString(System.currentTimeMillis()));
        String why = (String) consoles.call(id, "dev.aaaaPlusPlus", null);
        return why == null ? "ok: walk up and press A (AAAA++)" : why;
    }

    /** Any trainer battle one hit from won: the foe on the field at 1 HP, the rest of the team fainted. */
    @GetMapping("/dev/weaken")
    String weaken(@RequestParam String user) {
        return (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.weaken", null);
    }

    /** Drops a running console's party to 1 HP: walk into tall grass, lose, black out, and a bloodstain is left. */
    @GetMapping("/dev/faint")
    String faint(@RequestParam String user) {
        return (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.oneHp", null);
    }

    /** Gives a running console's party member (slot 0-5) Pokérus: state infected (default), cured or none. */
    @GetMapping("/dev/pokerus")
    String pokerus(@RequestParam String user, @RequestParam(defaultValue = "0") int slot,
                   @RequestParam(defaultValue = "infected") String state) {
        return (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.pokerus", Map.of("slot", slot, "state", state));
    }

    /** Puts a Pokémon into a running console's party: species as the ROM names it, moves comma-separated. */
    @GetMapping("/dev/mon")
    String mon(@RequestParam String user, @RequestParam String species, @RequestParam(defaultValue = "40") int level,
               @RequestParam(defaultValue = "Tackle") List<String> moves, @RequestParam(defaultValue = "false") boolean shiny) {
        return (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.give",
                Map.of("species", species, "level", level, "moves", moves, "shiny", shiny));
    }

    /**
     * Rings one of AAAA's calls again (badge, rocket, blackout, birb, champion, kanto, lost, beaten) the next time the
     * player stands free, or with call=forget forgets them all (the Pokégear's ??? comes back after a Reset).
     */
    @GetMapping("/dev/call")
    String call(@RequestParam String user, @RequestParam String call) {
        return (String) consoles.call(user.toLowerCase(Locale.ROOT), "dev.call", Map.of("call", call));
    }

    /** Drops the player's cached scoreboard data (it is read again from Redis) and, with type, adds a feed entry. */
    @GetMapping("/dev/nudge")
    String nudge(@RequestParam String user, @RequestParam(required = false) String type,
                 @RequestParam(defaultValue = "") String detail, @RequestParam(defaultValue = "0") int points) {
        String id = user.toLowerCase(Locale.ROOT);
        if (type != null) {
            var e = new ScoreEvent(id, type, detail, points, System.currentTimeMillis());
            redis.opsForStream().add("pibs:events", Map.of("user", id, "type", type, "detail", detail,
                    "points", Integer.toString(points), "at", Long.toString(e.at())));
            events.publishEvent(new LiveEvent("PROGRESS", e));
        }
        tracker.forget(id); // publishes SCOREBOARD_CHANGED with the re-read rows
        return "ok";
    }

    /**
     * Broadcasts the scoreboard with the player's grade (and its title) swapped, storing nothing: lets the grade-up
     * animations be watched on a real player's row. Without grade, broadcasts the real scoreboard again.
     */
    @GetMapping("/dev/grade")
    String grade(@RequestParam String user, @RequestParam(required = false) String grade,
                 @RequestParam(required = false) String title) {
        String id = user.toLowerCase(Locale.ROOT);
        var rows = tracker.scoreboard().stream().map(r -> grade == null || !r.userId().equals(id) ? r
                : new dev.pppp.model.ScoreRow(r.userId(), r.points(), r.badges(), r.caught(), r.seen(), r.game(),
                        r.online(), r.trainerScore(), title == null ? r.title() : title, grade, r.achievementPoints(),
                        r.achievementsUnlocked(), r.party(), r.location(), r.playTime(), r.johtoBadges(),
                        r.kantoBadges(), r.trainerName(), r.link())).toList();
        events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", rows));
        return "ok";
    }

    /**
     * The season countdown as it looks with this much time left: opens /play on it (SeasonCountdown.svelte). The last
     * day's is the one with less than a day left, e.g. ?hours=5; ?seconds=15 runs into the end; none, the ending
     * as those who come back later see it.
     */
    @GetMapping("/dev/countdown")
    void countdown(@RequestParam(defaultValue = "0") int days, @RequestParam(defaultValue = "0") int hours,
                   @RequestParam(defaultValue = "0") int minutes, @RequestParam(defaultValue = "0") int seconds,
                   HttpServletResponse res) throws IOException {
        res.sendRedirect("/play?countdown=" + (((days * 24L + hours) * 60 + minutes) * 60 + seconds));
    }

    @GetMapping("/dev/login")
    void login(@RequestParam(required = false) String email, HttpServletRequest req, HttpServletResponse res)
            throws IOException {
        if (email == null && !props.admins().isEmpty()) email = props.admins().getFirst(); // the sign-in button in dev
        if (email == null) throw new IllegalArgumentException("Pass ?email=");
        String id = email.toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9._+-]+@[a-z0-9.-]+")) throw new IllegalArgumentException("Not an e-mail address");
        List<GrantedAuthority> roles = new ArrayList<>(List.of(new SimpleGrantedAuthority("ROLE_PLAYER")));
        if (props.admins().stream().anyMatch(id::equalsIgnoreCase)) roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(id, "n/a", roles));
        new HttpSessionSecurityContextRepository().saveContext(context, req, res);
        res.sendRedirect("/play");
    }
}

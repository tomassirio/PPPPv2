package dev.pppp.service.game;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.model.ScoreRow;
import dev.pppp.repository.DaysRepository;
import dev.pppp.repository.ReignRepository;
import dev.pppp.repository.SnapshotRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The end of service (brain only): at {@link #AT} the whole of Redis is copied, once, to
 * {data}/eol/snapshot.json in tools/eol-report/dump.py's shape. Play goes on after it, but the End of Life Report and
 * PPPPv3's rewards are made from this copy, so nothing scored later counts. A brain that is down at that moment takes
 * it as soon as it is back. The standings of that moment are kept beside it, in {data}/eol/final.json, for the ending
 * every player sees the first time they are back (SeasonCountdown.svelte).
 */
@Service
public class EndOfService {
    private static final Logger log = LoggerFactory.getLogger(EndOfService.class);
    /** 31 December 2026, 17:00 in Argentina (20:00 UTC). The browser's notice says the same (lib/eol.svelte.ts). */
    public static final Instant AT =
            ZonedDateTime.of(2026, 12, 31, 17, 0, 0, 0, ZoneId.of("America/Argentina/Buenos_Aires")).toInstant();

    /** The standings at the end; days: user id -> days played; reigns: user id -> their longest run at #1 in ms. */
    public record Final(List<ScoreRow> rows, Map<String, Integer> days, Map<String, Long> reigns) {}

    private final SnapshotRepository redis;
    private final ProgressTracker tracker;
    private final DaysRepository days;
    private final ReignRepository reigns;
    private final ObjectMapper json;
    private final Path file;
    private final Path finalFile;
    private volatile Final standings;
    private final boolean brain;

    public EndOfService(SnapshotRepository redis, ProgressTracker tracker, DaysRepository days, ReignRepository reigns,
                        ObjectMapper json, PpppProperties props) {
        this.tracker = tracker;
        this.days = days;
        this.reigns = reigns;
        this.redis = redis;
        this.json = json;
        this.file = props.dataDir().resolve("eol").resolve("snapshot.json");
        this.finalFile = file.resolveSibling("final.json");
        this.brain = props.workers().role().servesWeb();
    }

    @Scheduled(fixedDelayString = "${pppp.jobs.end-of-service:10s}")
    public void watch() {
        if (!brain) return;
        snapshot(Instant.now()); // first: the report and the rewards need it
        keepStandings(Instant.now());
    }

    /** Writes the copy when {@code now} is past the end and there is none yet; true when it wrote one. */
    boolean snapshot(Instant now) {
        if (now.isBefore(AT) || Files.exists(file)) return false;
        try {
            write(file, redis.dump());
            log.info("End of service: Redis copied to {}", file);
            return true;
        } catch (IOException e) {
            log.error("End of service snapshot failed (tried again shortly): {}", e.getMessage());
            return false;
        }
    }

    /** Writes the standings when {@code now} is past the end and there are none yet; true when it wrote them. */
    boolean keepStandings(Instant now) {
        if (now.isBefore(AT) || Files.exists(finalFile)) return false;
        try {
            List<ScoreRow> rows = tracker.scoreboard();
            Map<String, Integer> played = new HashMap<>();
            Map<String, Long> first = new HashMap<>();
            rows.forEach(r -> played.put(r.userId(), days.count(r.userId())));
            reigns.longest(now.toEpochMilli()).forEach((user, r) -> first.put(user, r.ms()));
            write(finalFile, new Final(rows, played, first));
            return true;
        } catch (IOException e) {
            log.error("Final standings not kept (tried again shortly): {}", e.getMessage());
            return false;
        }
    }

    /** The standings at the end; null until then. */
    public Final standings() {
        if (standings == null && Files.exists(finalFile)) {
            try {
                standings = json.readValue(finalFile.toFile(), Final.class);
            } catch (IOException e) {
                log.error("Final standings unreadable: {}", e.getMessage());
            }
        }
        return standings;
    }

    /** By way of a .tmp: a half-written file never counts as written. */
    private void write(Path to, Object value) throws IOException {
        Files.createDirectories(to.getParent());
        Path tmp = to.resolveSibling(to.getFileName() + ".tmp");
        json.writeValue(tmp.toFile(), value);
        Files.move(tmp, to, StandardCopyOption.ATOMIC_MOVE);
    }
}

package dev.pppp.service.game;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.repository.SnapshotRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The end of service (brain only): at {@link #AT} the whole of Redis is copied, once, to
 * {data}/eol/snapshot.json in tools/eol-report/dump.py's shape. Play goes on after it, but the End of Life Report and
 * PPPPv3's rewards are made from this copy, so nothing scored later counts. A brain that is down at that moment takes
 * it as soon as it is back.
 */
@Service
public class EndOfService {
    private static final Logger log = LoggerFactory.getLogger(EndOfService.class);
    /** 31 December 2026, 17:00 in Argentina (20:00 UTC). The browser's notice says the same (lib/eol.svelte.ts). */
    public static final Instant AT =
            ZonedDateTime.of(2026, 12, 31, 17, 0, 0, 0, ZoneId.of("America/Argentina/Buenos_Aires")).toInstant();

    private final SnapshotRepository redis;
    private final ObjectMapper json;
    private final Path file;
    private final boolean brain;

    public EndOfService(SnapshotRepository redis, ObjectMapper json, PpppProperties props) {
        this.redis = redis;
        this.json = json;
        this.file = props.dataDir().resolve("eol").resolve("snapshot.json");
        this.brain = props.workers().role().servesWeb();
    }

    @Scheduled(fixedDelayString = "${pppp.jobs.end-of-service:10s}")
    public void watch() {
        if (brain) snapshot(Instant.now());
    }

    /** Writes the copy when {@code now} is past the end and there is none yet; true when it wrote one. */
    boolean snapshot(Instant now) {
        if (now.isBefore(AT) || Files.exists(file)) return false;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("snapshot.json.tmp");
            json.writeValue(tmp.toFile(), redis.dump());
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE); // a half-written copy never counts as taken
            log.info("End of service: Redis copied to {}", file);
            return true;
        } catch (IOException e) {
            log.error("End of service snapshot failed (tried again shortly): {}", e.getMessage());
            return false;
        }
    }
}

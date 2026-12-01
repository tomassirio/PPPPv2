package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import dev.pppp.service.PlayerConsoles;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The Game Boy Printer (SameBoy's, plugged into every console without a link cable: sameboy_jni.c). Once a second
 * each awake console's paper is taken. A job can be several print commands (the Photo Studio's is two, the next one's
 * data sent for seconds once the printer has finished the last): a printout is done once the printer is idle and the
 * game has started no serial transfer for pppp.printer.quiet (3 s), then written 3x as data/prints/{user}/{id}.png (the newest pppp.retention.printouts kept) and
 * announced as PRINTED {user, id, at}.
 */
@Service
public class Printouts {
    private static final Logger log = LoggerFactory.getLogger(Printouts.class);
    static final int WIDTH = 160, SCALE = 3;
    private final int keep;
    /** pppp.printer: quiet, and maxWait since the last image whatever the serial port does. */
    private final long quietMs, maxWaitMs;

    private record Paper(int[] pixels, long last, long transfers, long image) {}

    private final PlayerConsoles consoles;
    private final ApplicationEventPublisher events;
    private final Path dir;
    private final Map<String, Paper> feeding = new ConcurrentHashMap<>();

    public Printouts(PlayerConsoles consoles, ApplicationEventPublisher events, PpppProperties props) {
        this.consoles = consoles;
        this.events = events;
        this.dir = props.dataDir().resolve("prints");
        this.keep = props.retention().printouts();
        this.quietMs = props.printer().quiet().toMillis();
        this.maxWaitMs = props.printer().maxWait().toMillis();
    }

    @Scheduled(fixedDelayString = "${pppp.jobs.printouts:1s}")
    void poll() {
        long now = System.currentTimeMillis();
        for (String user : consoles.awake()) {
            var paper = consoles.takePaper(user);
            if (paper == null) continue;
            long t = paper.transfers();
            if (paper.pixels() != null) {
                feeding.merge(user, new Paper(paper.pixels(), now, t, now), (a, b) -> new Paper(concat(a.pixels(), b.pixels()), now, t, now));
            } else {
                // still printing, or the game still sending (the next part's data): not quiet yet
                feeding.computeIfPresent(user, (u, p) -> paper.printing() || p.transfers() != t ? new Paper(p.pixels(), now, t, p.image()) : p);
            }
        }
        feeding.forEach((user, paper) -> {
            if ((now - paper.last() < quietMs && now - paper.image() < maxWaitMs) || !feeding.remove(user, paper)) return;
            try {
                String id = Long.toString(now);
                write(paper.pixels(), file(user, id));
                prune(user);
                events.publishEvent(new LiveEvent("PRINTED", Map.of("user", user, "id", id, "at", now)));
            } catch (IOException e) {
                log.warn("Could not keep {}'s printout: {}", user, e.getMessage());
            }
        });
    }

    /** A printout of the player's, or null when there is none by that id. */
    public Path find(String user, String id) {
        if (!id.matches("\\d{1,19}")) return null;
        Path f = file(user, id);
        return Files.isRegularFile(f) ? f : null;
    }

    private Path file(String user, String id) {
        return dir.resolve(user.replaceAll("[^a-z0-9@._-]", "_")).resolve(id + ".png");
    }

    static void write(int[] pixels, Path to) throws IOException {
        int rows = pixels.length / WIDTH;
        BufferedImage img = new BufferedImage(WIDTH * SCALE, rows * SCALE, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < rows * SCALE; y++) {
            for (int x = 0; x < WIDTH * SCALE; x++) img.setRGB(x, y, pixels[(y / SCALE) * WIDTH + x / SCALE]);
        }
        Files.createDirectories(to.getParent());
        Path tmp = to.resolveSibling(to.getFileName() + ".tmp");
        ImageIO.write(img, "png", tmp.toFile());
        Files.move(tmp, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private void prune(String user) throws IOException {
        try (Stream<Path> files = Files.list(file(user, "0").getParent())) {
            files.filter(p -> p.toString().endsWith(".png"))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString().length())
                            .thenComparing(p -> p.getFileName().toString()).reversed())
                    .skip(keep).forEach(p -> p.toFile().delete());
        }
    }

    private static int[] concat(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}

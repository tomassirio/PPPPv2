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
 * each awake console's paper is taken; a printout is done when nothing more came for {@link #QUIET_MS} (a Pokédex
 * page is two print commands), then written 3x as data/prints/{user}/{id}.png (the newest {@link #KEEP} kept) and
 * announced as PRINTED {user, id, at}. What prints within {@link #SAME_JOB_MS} of the last printout (the Photo
 * Studio prints in parts seconds apart) is added under it, in the same file, and PRINTED goes out again for that id.
 */
@Service
public class Printouts {
    private static final Logger log = LoggerFactory.getLogger(Printouts.class);
    static final int WIDTH = 160, SCALE = 3, KEEP = 20;
    static final long QUIET_MS = 4_000, SAME_JOB_MS = 30_000;

    private record Paper(int[] pixels, long last) {}

    private record Done(String id, int[] pixels, long at) {}

    private final PlayerConsoles consoles;
    private final ApplicationEventPublisher events;
    private final Path dir;
    private final Map<String, Paper> feeding = new ConcurrentHashMap<>();
    private final Map<String, Done> latest = new ConcurrentHashMap<>();

    public Printouts(PlayerConsoles consoles, ApplicationEventPublisher events, PpppProperties props) {
        this.consoles = consoles;
        this.events = events;
        this.dir = props.dataDir().resolve("prints");
    }

    @Scheduled(fixedDelay = 1_000)
    void poll() {
        long now = System.currentTimeMillis();
        for (String user : consoles.awake()) {
            int[] more = consoles.takePaper(user);
            if (more != null) feeding.merge(user, new Paper(more, now), (a, b) -> new Paper(concat(a.pixels(), b.pixels()), now));
        }
        feeding.forEach((user, paper) -> {
            if (now - paper.last() < QUIET_MS || !feeding.remove(user, paper)) return;
            try {
                Done before = latest.get(user);
                boolean more = before != null && now - before.at() < SAME_JOB_MS;
                String id = more ? before.id() : Long.toString(now);
                int[] pixels = more ? concat(before.pixels(), paper.pixels()) : paper.pixels();
                write(pixels, file(user, id));
                latest.put(user, new Done(id, pixels, now));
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
                    .skip(KEEP).forEach(p -> p.toFile().delete());
        }
    }

    private static int[] concat(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}

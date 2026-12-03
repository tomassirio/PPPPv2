package dev.pppp.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.PpppApplication;
import dev.pppp.TestRedis;
import dev.pppp.emulator.Button;
import dev.pppp.service.LinkService;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.ProgressTracker;
import dev.pppp.service.worker.ConsoleRouter;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A link between consoles on two workers: the brain (this context) accepts a challenge, each worker plugs a network
 * cable, the brain relays the bytes, and both games meet in the Trade Center and see each other's party. Real parked
 * Crystal games from data/ (skipped without them).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pppp.workers.role=brain", "pppp.workers.secret=s3cret"})
@DirtiesContext
@Import(TestRedis.class)
class CrossWorkerLinkTest {
    static final String CRYSTAL = "pokemon-crystal-version-usa-europe-rev-1", A = "pib.cami@example.com", B = "linktest@local";
    static final Path SOURCE = Path.of("../../data"), DATA;
    /** pokecrystal11.sym: wOTPartyCount, wPartyCount. */
    static final int OT_PARTY = 0xD280, PARTY = 0xDCD7;

    static {
        try {
            DATA = Files.createTempDirectory("ppp-cross-link");
            Files.createDirectories(DATA.resolve("roms"));
            Path rom = SOURCE.resolve("roms/" + CRYSTAL + ".gbc");
            if (Files.exists(rom)) Files.copy(rom, DATA.resolve("roms/" + CRYSTAL + ".gbc"));
            for (String u : List.of(A, B)) {
                Path dir = Files.createDirectories(DATA.resolve("saves/" + u));
                for (String ext : List.of(".sav", ".state")) {
                    Path f = SOURCE.resolve("saves/" + u + "/" + CRYSTAL + ext);
                    if (Files.exists(f)) Files.copy(f, dir.resolve(CRYSTAL + ext));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void dataDir(DynamicPropertyRegistry r) {
        r.add("pppp.data-dir", DATA::toString);
    }

    @LocalServerPort int port;
    @Autowired ConsoleRouter router;
    @Autowired PlayerConsoles brainConsoles;
    @Autowired LinkService link;
    @Autowired ProgressTracker tracker;
    @Autowired WorkerHub hub;
    @Autowired RedisConnectionDetails redis;
    final Map<String, ConfigurableApplicationContext> workers = new HashMap<>();

    @AfterEach
    void stopWorkers() {
        workers.values().forEach(ConfigurableApplicationContext::close);
    }

    private void startWorker(String name) {
        var r = redis.getStandalone();
        workers.put(name, new SpringApplicationBuilder(PpppApplication.class).run(
                "--server.port=0", "--pppp.workers.role=worker", "--pppp.workers.secret=s3cret", "--HOSTNAME=" + name,
                "--pppp.workers.brain=ws://127.0.0.1:" + port + "/internal/worker", "--pppp.data-dir=" + DATA,
                "--spring.data.redis.host=" + r.getHost(), "--spring.data.redis.port=" + r.getPort()));
    }

    /** The player's console, on whichever worker runs it. */
    private PlayerConsoles consolesOf(String user) {
        return workers.get(router.worker(user)).getBean(PlayerConsoles.class);
    }

    private String map(String user) {
        return (String) router.call(user, "dig.map", null);
    }

    private void tap(Button a, Button b) throws InterruptedException {
        if (a != null) router.hold(A, a, true);
        if (b != null) router.hold(B, b, true);
        Thread.sleep(100);
        if (a != null) router.hold(A, a, false);
        if (b != null) router.hold(B, b, false);
        Thread.sleep(400);
    }

    /** The player's (x, y) in the room: wXCoord, wYCoord follow wMapGroup, wMapNumber, wYCoord. */
    private int[] xy(String user) {
        byte[] b = router.readBytes(user, 0xDCB5 + 2, 2); // pokecrystal11.sym wMapGroup = DCB5
        return b == null ? null : new int[] {b[1] & 0xFF, b[0] & 0xFF};
    }

    private Button toward(String user, int[] seat) {
        int[] at = xy(user);
        if (at == null || at[0] == seat[0] && at[1] == seat[1]) return null;
        return at[1] > 5 ? Button.UP : at[0] < seat[0] ? Button.RIGHT : at[0] > seat[0] ? Button.LEFT : Button.UP;
    }

    private int[] party(String user, int at) {
        byte[] b = router.readBytes(user, at, 7);
        if (b == null) return null;
        int[] out = new int[7];
        for (int i = 0; i < 7; i++) out[i] = b[i] & 0xFF;
        return Arrays.copyOf(out, 1 + Math.min(6, out[0]));
    }

    @Test
    void consolesOnTwoWorkersTradeThroughTheBrain() throws Exception {
        assumeTrue(Files.exists(DATA.resolve("roms/" + CRYSTAL + ".gbc"))
                && Files.exists(DATA.resolve("saves/" + A + "/" + CRYSTAL + ".state"))
                && Files.exists(DATA.resolve("saves/" + B + "/" + CRYSTAL + ".state")), "no parked games in data/");
        startWorker("w1");
        startWorker("w2");
        waitFor(() -> hub.workers().size() == 2, "both workers");
        link.presence(u -> true); // no browser tabs here
        for (String u : List.of(A, B)) {
            brainConsoles.pick(u, CRYSTAL);
            tracker.setCableClubMode(u, ProgressTracker.OPEN);
            router.open(u);
        }
        assertThat(router.worker(A)).isNotEqualTo(router.worker(B)); // the least loaded worker each
        Thread.sleep(2000); // the parked games resume
        for (String u : List.of(A, B)) router.call(u, "dig.openCableClub", null); // the game's own club, as Open does
        for (String u : List.of(A, B)) { // out of whatever menu the parked game was in
            for (int i = 0; i < 40 && router.call(u, "dig.blocker", null) != null; i++) {
                router.hold(u, Button.B, true);
                Thread.sleep(100);
                router.hold(u, Button.B, false);
                Thread.sleep(400);
            }
            assertThat(router.call(u, "dig.blocker", null)).as(u + " free to go").isNull();
        }
        int[] partyA = party(A, PARTY), partyB = party(B, PARTY);

        link.challenge(A, B, "TRADE");
        link.accept(B);
        assertThat(router.peerOf(A)).isEqualTo(B);
        assertThat(router.linkedWith(B)).isEqualTo(A);

        Thread.sleep(5000); // the dig
        for (int i = 0; i < 120 && !("TRADE_CENTER".equals(map(A)) && "TRADE_CENTER".equals(map(B))); i++) tap(Button.A, Button.A);
        Thread.sleep(2000); // walked in (a map read mid-load is null: read once it settled)
        for (int i = 0; i < 20 && !("TRADE_CENTER".equals(map(A)) && "TRADE_CENTER".equals(map(B))); i++) Thread.sleep(250);
        assertThat(map(A)).isEqualTo("TRADE_CENTER");
        assertThat(map(B)).isEqualTo("TRADE_CENTER");
        // pret maps/TradeCenter.asm: the console from (3,4) facing right or (6,4) facing left; the friend has the other.
        shot("target/trade-center-entry.png"); // A's chair marked while they walk to it
        int[] seatA = {6, 4}, seatB = {6, 4};
        for (int i = 0; i < 30; i++) {
            if (i == 12 && toward(A, seatA) != null) seatA = new int[] {3, 4};
            if (i == 12 && toward(B, seatB) != null) seatB = new int[] {3, 4};
            Button ma = toward(A, seatA), mb = toward(B, seatB);
            if (ma == null && mb == null) break;
            tap(ma, mb);
        }
        assertThat(Ghosts.seat(router.readBytes(A, 0xD4D6, 13 * 0x28), new int[] {3, 6})).as("A's own chair, marked on their screen").isEqualTo(seatA);
        assertThat(Ghosts.seat(router.readBytes(B, 0xD4D6, 13 * 0x28), new int[] {3, 6})).as("B's own chair").isEqualTo(seatB);
        tap(seatA[0] == 6 ? Button.LEFT : Button.RIGHT, seatB[0] == 6 ? Button.LEFT : Button.RIGHT);
        // The friend object on the other chair is invisible (PokecenterDig.invisibleFriend): the partner's ghost is drawn there.
        Thread.sleep(500);
        assertThat(workers.get(router.worker(A)).getBean(Ghosts.class).onScreen(A)).extracting(Ghosts.OnScreen::user).containsExactly(A, B);
        assertThat(workers.get(router.worker(B)).getBean(Ghosts.class).onScreen(B)).extracting(Ghosts.OnScreen::user).containsExactly(B, A);
        shot("target/trade-center.png");
        tap(Button.A, Button.A); // talk to the console: "PLEASE WAIT!"
        boolean exchanged = false;
        for (int s = 0; s < 120 && !exchanged; s++) {
            Thread.sleep(1000);
            exchanged = Arrays.equals(party(A, OT_PARTY), partyB) && Arrays.equals(party(B, OT_PARTY), partyA);
        }
        assertThat(exchanged).as("each sees the other's party, the bytes relayed by the brain").isTrue();

        link.unplug(A);
        assertThat(router.peerOf(A)).isNull();
        assertThat(consolesOf(B).linkedWith(B)).isNull();
    }

    /** A's next frame as a PNG, for a look by eye. */
    private void shot(String file) throws Exception {
        int[][] seen = new int[1][];
        consolesOf(A).onFrame((user, px) -> { if (user.equals(A)) seen[0] = px.clone(); });
        Thread.sleep(300);
        if (seen[0] == null) return;
        var img = new BufferedImage(160, 144, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 160, 144, seen[0], 0, 160);
        ImageIO.write(img, "png", new File(file));
    }

    private static void waitFor(BooleanSupplier condition, String what) throws InterruptedException {
        long end = System.nanoTime() + 30_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("Timed out waiting for " + what);
            Thread.sleep(50);
        }
    }
}

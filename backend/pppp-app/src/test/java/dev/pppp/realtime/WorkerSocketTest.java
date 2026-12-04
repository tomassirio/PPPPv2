package dev.pppp.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.pppp.PpppApplication;
import dev.pppp.TestRedis;
import dev.pppp.emulator.Button;
import dev.pppp.emulator.TestRom;
import dev.pppp.model.LiveEvent;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.service.worker.ConsoleStatus;
import dev.pppp.service.worker.WorkerOps;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** A brain (this test's context) and a console worker (a second context in this JVM) over a real /internal/worker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pppp.workers.role=brain", "pppp.workers.secret=s3cret"})
@DirtiesContext
@Import(TestRedis.class)
class WorkerSocketTest {
    static final Path DATA;
    static {
        try {
            DATA = Files.createTempDirectory("ppp-worker-test");
            TestRom.write(Files.createDirectories(DATA.resolve("roms"))); // cartridge "test"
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
    @Autowired WorkerHub hub;
    @Autowired RedisConnectionDetails redis;
    @Autowired ConfigurableApplicationContext brain;
    ConfigurableApplicationContext worker;

    @BeforeEach
    void startWorker() {
        var r = redis.getStandalone();
        worker = new SpringApplicationBuilder(PpppApplication.class).run( // args: above application.yml
                "--server.port=0", "--pppp.workers.role=worker", "--pppp.workers.secret=s3cret",
                "--pppp.workers.brain=ws://127.0.0.1:" + port + "/internal/worker", "--pppp.data-dir=" + DATA,
                "--spring.data.redis.host=" + r.getHost(), "--spring.data.redis.port=" + r.getPort());
        waitFor(() -> !hub.workers().isEmpty(), "the worker to say hello");
    }

    @AfterEach
    void stopWorker() {
        if (worker.isActive()) worker.close();
    }

    @Test
    void theBrainRunsAConsoleOnTheWorker() {
        brainConsoles.pick("pib@x.y", "test"); // Redis: the worker reads the same pick
        router.call("pib@x.y", "open", null);
        assertThat(router.worker("pib@x.y")).isNotNull();
        assertThat(brainConsoles.running()).as("nothing boots on the brain").isEmpty();
        assertThat(worker.getBean(PlayerConsoles.class).running()).containsExactly("pib@x.y");
        ConsoleStatus s = router.call("pib@x.y", "status", null, ConsoleStatus.class);
        assertThat(s.awake()).isTrue();
        waitFor(() -> router.awake().contains("pib@x.y"), "the worker to say it plays"); // the scoreboard's "online"
        assertThatThrownBy(() -> router.call("pib@x.y", "link", Map.of("peer", "nobody@x.y")))
                .isInstanceOf(IllegalStateException.class).hasMessage("Both consoles must be open to link");
    }

    @Test
    void aWorkersScoreboardSaysWhoIsOnlineEverywhere() {
        brainConsoles.pick("pib@x.y", "test");
        router.call("pib@x.y", "open", null);
        waitFor(() -> router.awake().contains("pib@x.y"), "the worker to say it plays");
        List<LiveEvent> events = new CopyOnWriteArrayList<>();
        brain.addApplicationListener(ApplicationListener.<LiveEvent>forPayload(events::add));
        // As a worker without pib's console would send it: pib offline
        worker.getBean(WorkerClient.class).note("event", null, Map.of("type", "SCOREBOARD_CHANGED",
                "payload", List.of(Map.of("userId", "pib@x.y", "online", false))));
        waitFor(() -> events.stream().anyMatch(e -> "SCOREBOARD_CHANGED".equals(e.type())
                && e.payload() instanceof List<?> rows && !rows.isEmpty() && rows.get(0) instanceof Map<?, ?> row
                && Boolean.TRUE.equals(row.get("online"))), "the brain to say pib is online");
    }

    @Test
    void picturesOfAWatchedConsoleReachTheBrain() {
        List<byte[]> pngs = new CopyOnWriteArrayList<>();
        router.onFrame((user, png) -> {
            if (user.equals("eye@x.y")) pngs.add(png);
        });
        brainConsoles.pick("eye@x.y", "test");
        router.watching("eye@x.y", "play", true); // before open: the router tells its new worker
        router.call("eye@x.y", "open", null);
        waitFor(() -> !pngs.isEmpty(), "a picture from the worker");
        assertThat(pngs.get(0)).startsWith(0x89, 'P', 'N', 'G');
        assertThat(worker.getBean(WorkerOps.class).watched("eye@x.y")).isTrue();
    }

    @Test
    void brainCallersReachConsolesOnTheWorker() {
        for (String u : List.of("ann@x.y", "bob@x.y")) {
            brainConsoles.pick(u, "test");
            router.open(u);
        }
        router.hold("ann@x.y", Button.A, true);
        router.releaseAll("ann@x.y");
        router.link("ann@x.y", "bob@x.y");
        assertThat(router.linkedWith("bob@x.y")).isEqualTo("ann@x.y");
        assertThat(worker.getBean(PlayerConsoles.class).linkedWith("ann@x.y")).isEqualTo("bob@x.y");
        assertThat(router.readBytes("ann@x.y", 0x0100, 4)).hasSize(4);
        assertThat(router.sessions()).extracting(PlayerConsoles.Session::userId).contains("ann@x.y", "bob@x.y");
        router.unlink("ann@x.y");
        assertThat(router.linkedWith("bob@x.y")).isNull();
    }

    @Test
    void aWorkerGoingAwayUnplacesItsPlayers() {
        List<String> lost = new CopyOnWriteArrayList<>();
        router.onLost(lost::add); // screens close 4503, link sessions end
        brainConsoles.pick("pal@x.y", "test");
        router.call("pal@x.y", "open", null);
        worker.close();
        waitFor(() -> router.worker("pal@x.y") == null, "the brain to notice");
        waitFor(() -> lost.contains("pal@x.y"), "its player lost");
    }

    @Test
    void aSecondSocketReplacesTheFirstOnceNotForever() throws InterruptedException {
        WorkerClient client = worker.getBean(WorkerClient.class);
        WebSocket first = client.socket;
        Thread.ofVirtual().start(client::dial).join(); // a stray second dial: the brain closes the first as replaced
        WebSocket second = client.socket;
        assertThat(second).isNotSameAs(first);
        Thread.sleep(3000); // the old ping-pong redialed on every replaced close, once a second
        assertThat(client.socket).as("still the second socket").isSameAs(second);
        assertThat(hub.workers()).containsExactly(client.name());
    }

    @Test
    void theWrongSecretIsTurnedAway() {
        assertThatThrownBy(() -> HttpClient.newHttpClient().newWebSocketBuilder()
                .header(WorkerHub.SECRET_HEADER, "guess")
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/internal/worker"), new WebSocket.Listener() {}).join())
                .isInstanceOf(CompletionException.class);
    }

    private static void waitFor(BooleanSupplier condition, String what) {
        long end = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("Timed out waiting for " + what);
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}

package dev.pppp.realtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.worker.Wire;
import dev.pppp.service.worker.Screens;
import dev.pppp.service.worker.WorkerOps;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A console worker's end of /internal/worker: dials the brain (again and again while it is away), runs its calls
 * through {@link WorkerOps}, and sends back its events, the console callbacks and (later tasks) frames.
 */
@Component
@ConditionalOnProperty(name = "pppp.workers.role", havingValue = "worker")
public class WorkerClient {
    private static final Logger log = LoggerFactory.getLogger(WorkerClient.class);
    /** java.net.http's WebSocket takes one send at a time: everything goes through this queue, in order. */
    private final BlockingQueue<Object> out = new LinkedBlockingQueue<>(10_000);
    /** Network cable bytes go before everything else: a byte on its way stalls a game. */
    private final BlockingQueue<ByteBuffer> urgent = new LinkedBlockingQueue<>();
    private final List<Consumer<Wire.Binary>> binaries = new CopyOnWriteArrayList<>();
    private final PpppProperties.Workers settings;
    private final PlayerConsoles consoles;
    private final WorkerOps ops;
    private final Wire wire;
    private final String name;
    private final int cap;
    volatile WebSocket socket;
    private volatile boolean stopping;

    private final Ghosts ghosts;
    private volatile Set<String> lastAwake;

    /** name: the pod's (HOSTNAME, a StatefulSet's stable one), how the brain tells workers apart. */
    WorkerClient(PpppProperties props, PlayerConsoles consoles, WorkerOps ops, Screens screens, Ghosts ghosts, ObjectMapper json,
                 @Value("${HOSTNAME:local}") String name) {
        this.name = name;
        this.ghosts = ghosts;
        this.settings = props.workers();
        this.consoles = consoles;
        this.ops = ops;
        this.wire = new Wire(json);
        this.cap = props.consoles().max();
        // Pictures of watched consoles (Screens encodes only those); the same picture again goes as an empty frame.
        Map<String, byte[]> sent = new ConcurrentHashMap<>();
        screens.onPng((user, png) -> sendBinary(Wire.binary(Wire.FRAME, user, sent.put(user, png) == png ? new byte[0] : png)));
        consoles.onAudio((user, samples) -> {
            if (!ops.wants(user, "audio")) return;
            ByteBuffer b = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            b.asShortBuffer().put(samples);
            sendBinary(Wire.binary(Wire.AUDIO, user, b.array()));
        });
        ops.cableOut((user, m) -> {
            if (socket != null) urgent.add(ByteBuffer.wrap(Wire.binary(Wire.CABLE, user, m)));
        });
        binaries.add(b -> {
            if (b.kind() == Wire.CABLE) consoles.cableReceive(b.user(), b.payload());
        });
        consoles.onCut(user -> note("cut", user, null));
        consoles.onAway(user -> note("away", user, null));
        consoles.onIdle(user -> note("idle", user, null));
        Thread.ofVirtual().name("worker-out").start(this::drain);
        Thread.ofVirtual().name("worker-dial").start(this::dial);
        Thread.ofVirtual().name("worker-spots").start(this::spots);
    }

    /** Where this worker's players stand, to the brain (and through it every other worker): what moved, ~30 times a second. */
    private void spots() {
        while (!stopping) {
            try {
                Thread.sleep(33);
            } catch (InterruptedException e) {
                return;
            }
            if (socket == null) continue;
            Set<String> awake = consoles.awake();
            if (!awake.equals(lastAwake)) {
                lastAwake = awake;
                note("awake", null, List.copyOf(awake)); // the brain's "online"
            }
            List<Ghosts.Mark> moved = ghosts.changed();
            if (!moved.isEmpty()) note("spots", null, moved);
        }
    }

    /** Binary frames from the brain (later tasks: Ghosts, cable bytes). */
    public void onBinary(Consumer<Wire.Binary> listener) {
        binaries.add(listener);
    }

    public String name() {
        return name;
    }

    @EventListener
    public void event(LiveEvent event) {
        note("event", null, Map.of("type", event.type(), "payload", event.payload() == null ? Map.of() : event.payload()));
    }

    public void note(String kind, String user, Object data) {
        offer(new Wire.Note(kind, user, data));
    }

    public void sendBinary(byte[] frame) {
        if (socket != null) offer(ByteBuffer.wrap(frame));
    }

    private void offer(Object message) {
        if (!out.offer(message)) log.warn("Worker socket queue full: dropped a {}", message.getClass().getSimpleName());
    }

    void dial() {
        long backoff = 1;
        while (!stopping) {
            WebSocket s = null;
            try {
                s = HttpClient.newHttpClient().newWebSocketBuilder()
                        .header(WorkerHub.SECRET_HEADER, settings.secret())
                        .connectTimeout(Duration.ofSeconds(5))
                        .buildAsync(settings.brain(), new Listener()).join();
                out.clear(); // what was queued while away is stale; the hello says what runs now
                urgent.clear();
                ghosts.reconnected(); // the brain sends the others again, ours go out again
                lastAwake = null;
                ops.forgetWants(); // and who watches what (its hello answer)
                // On s before it is the socket: the drain thread sends nothing on it meanwhile ("Send pending")
                send(s, new Wire.Note("hello", null, Map.of("name", name, "cap", cap, "running", List.copyOf(consoles.running()))));
                socket = s;
                log.info("Worker {} connected to {}", name, settings.brain());
                if (s.isInputClosed()) redial(s); // closed before it was ours: its listener let it go
                return; // Listener.onClose / onError dials again
            } catch (RuntimeException e) {
                if (s != null) s.abort(); // half made: never a second live socket, whose close would dial again
                log.info("Brain not reachable at {} ({}), again in {} s", settings.brain(), e.getMessage(), backoff);
                sleep(backoff);
                backoff = Math.min(30, backoff * 2);
            }
        }
    }

    /**
     * Dials again when the current socket ends. Only the current one: the brain closes a socket a newer hello replaced,
     * and dialing on that close made two sockets replace each other once a second, forever (prod, 2026-12-04).
     */
    private void redial(WebSocket ended) {
        synchronized (this) {
            if (socket != ended) return;
            socket = null;
        }
        if (!stopping) Thread.ofVirtual().name("worker-dial").start(() -> {
            sleep(1);
            dial();
        });
    }

    private void drain() {
        while (!stopping) {
            try {
                Object m = urgent.poll();
                if (m == null) m = out.poll(1, TimeUnit.MILLISECONDS);
                if (m != null) send(m);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                log.debug("Worker socket send failed: {}", e.getMessage());
            }
        }
    }

    private void send(Object m) {
        WebSocket s = socket;
        if (s != null) send(s, m);
    }

    private void send(WebSocket s, Object m) {
        try {
            if (m instanceof ByteBuffer b) s.sendBinary(b, true).join();
            else s.sendText(wire.text(m), true).join();
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String whole = text.toString();
                text.setLength(0);
                Thread.ofVirtual().start(() -> handle(whole));
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            byte[] chunk = new byte[data.remaining()];
            data.get(chunk);
            bytes.writeBytes(chunk);
            if (last) {
                Wire.Binary b = Wire.binary(ByteBuffer.wrap(bytes.toByteArray()));
                bytes.reset();
                binaries.forEach(l -> l.accept(b));
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            log.warn("Brain closed the worker socket ({} {})", status, reason);
            redial(ws);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            log.warn("Worker socket failed: {}", error.getMessage());
            redial(ws);
        }
    }

    private void handle(String text) {
        try {
            if (!(wire.read(text) instanceof Wire.Call call)) return;
            Wire.Reply reply = ops.run(call);
            if (call.id() != 0) offer(reply);
        } catch (JsonProcessingException e) {
            log.warn("Unreadable message from the brain: {}", e.getMessage());
        }
    }

    private static void sleep(long seconds) {
        try {
            Thread.sleep(seconds * 1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventListener(ContextClosedEvent.class)
    public void stop() {
        stopping = true;
        WebSocket s = socket;
        if (s != null) s.sendClose(WebSocket.NORMAL_CLOSURE, "worker stopping");
    }
}

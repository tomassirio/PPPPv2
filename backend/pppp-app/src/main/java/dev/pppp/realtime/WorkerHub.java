package dev.pppp.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import com.fasterxml.jackson.core.type.TypeReference;
import dev.pppp.model.GameSummary;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.ProgressTracker;
import org.springframework.context.event.EventListener;
import dev.pppp.service.LinkService;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.service.worker.Wire;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * The brain's end of /internal/worker: one socket per console worker. Calls go out through {@link ConsoleRouter},
 * replies complete them; a worker's notes (events, away, idle) and frames come back here.
 */
@Component
public class WorkerHub extends AbstractWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(WorkerHub.class);
    static final String SECRET_HEADER = "X-Worker-Secret";

    private final ConsoleRouter router;
    private final Ghosts ghosts;
    private final ProgressTracker tracker;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;
    private final Wire wire;
    private final byte[] secret;
    private final Duration timeout;
    /** worker name -> its socket; session id -> worker name. */
    private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
    private final Map<String, String> names = new ConcurrentHashMap<>();
    private final Map<Long, CompletableFuture<Wire.Reply>> pending = new ConcurrentHashMap<>();
    /** Notes run one at a time, in the order they came. */
    private final ExecutorService notesInOrder = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final List<BiConsumer<String, Wire.Note>> notes = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<String, Wire.Binary>> binaries = new CopyOnWriteArrayList<>();

    WorkerHub(ConsoleRouter router, Ghosts ghosts, ProgressTracker tracker, ApplicationEventPublisher events, ObjectMapper json,
              PpppProperties props, LinkService links) {
        this.router = router;
        this.tracker = tracker;
        this.ghosts = ghosts;
        this.json = json;
        this.events = events;
        this.wire = new Wire(json);
        this.secret = props.workers().secret().getBytes(StandardCharsets.UTF_8);
        this.timeout = props.workers().replyTimeout();
        if (props.workers().role() == PpppProperties.Role.BRAIN) {
            router.transport(this::send);
            tracker.awake(router::awake);
            ghosts.peers(links::partner); // the brain has no consoles: who is linked comes from the sessions
        }
    }

    /** Refuses a handshake without the shared secret (and every one while no secret is set). */
    HandshakeInterceptor secretCheck() {
        return new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                           Map<String, Object> attributes) {
                String given = request.getHeaders().getFirst(SECRET_HEADER);
                boolean ok = secret.length > 0 && given != null
                        && MessageDigest.isEqual(secret, given.getBytes(StandardCharsets.UTF_8));
                if (!ok) response.setStatusCode(HttpStatus.FORBIDDEN);
                return ok;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler, Exception e) {}
        };
    }

    /** Unasked messages from workers (worker name, note), for Ghosts, frames and the like. */
    public void onNote(BiConsumer<String, Wire.Note> listener) {
        notes.add(listener);
    }

    public void onBinary(BiConsumer<String, Wire.Binary> listener) {
        binaries.add(listener);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(4 * 1024 * 1024);
        session.setBinaryMessageSizeLimit(4 * 1024 * 1024);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        Object m = wire.read(message.getPayload());
        if (m instanceof Wire.Reply r) {
            CompletableFuture<Wire.Reply> f = pending.remove(r.id());
            if (f != null) f.complete(r);
        } else if (m instanceof Wire.Note n) {
            // Not on this socket's thread: a handler may call the worker back, and its reply comes in on this thread.
            notesInOrder.execute(() -> {
                try {
                    note(session, n);
                } catch (RuntimeException e) {
                    log.warn("Worker note {} failed", n.kind(), e);
                }
            });
        }
    }

    @SuppressWarnings("unchecked")
    private void note(WebSocketSession session, Wire.Note n) {
        if ("hello".equals(n.kind())) {
            Map<String, Object> d = (Map<String, Object>) n.data();
            String name = (String) d.get("name");
            WebSocketSession old = sockets.put(name, new ConcurrentWebSocketSessionDecorator(session, 5000, 8 * 1024 * 1024));
            names.put(session.getId(), name);
            if (old != null && !old.getId().equals(session.getId())) close(old);
            router.hello(name, ((Number) d.get("cap")).intValue(), (List<String>) d.get("running"));
            send(name, new Wire.Call(0, "spots", null, Map.of("marks", ghosts.all()))); // everyone it has not heard of
            log.info("Worker {} connected, running {}", name, d.get("running"));
            return;
        }
        String worker = names.get(session.getId());
        if (worker == null) return; // no hello yet
        if ("event".equals(n.kind())) {
            Map<String, Object> d = (Map<String, Object>) n.data();
            if ("SCOREBOARD_CHANGED".equals(d.get("type")) && d.get("payload") instanceof List<?> rows) {
                // A worker knows only its own consoles: "online" is everyone's, known here
                Set<String> awake = router.awake();
                for (Object r : rows) if (r instanceof Map<?, ?> row) ((Map<String, Object>) row).put("online", awake.contains(row.get("userId")));
            }
            events.publishEvent(new LiveEvent((String) d.get("type"), d.get("payload")));
            // The worker wrote this player's progress to Redis: here and on the other workers, read it again.
            if (d.get("payload") instanceof Map<?, ?> p && p.get("user") instanceof String user) {
                if ("GAME_STATE".equals(d.get("type"))) tracker.confirmed(user, json.convertValue(p.get("state"), GameSummary.class));
                tracker.forgetStored(user);
                forget(worker, user, false);
            }
            return;
        }
        if ("awake".equals(n.kind())) router.awake(worker, Set.copyOf((List<String>) n.data()));
        else if ("spots".equals(n.kind())) spots(worker, json.convertValue(n.data(), new TypeReference<List<Ghosts.Mark>>() {}));
        else if ("away".equals(n.kind()) || "idle".equals(n.kind()) || "cut".equals(n.kind())) router.remote(n.kind(), n.user());
        else notes.forEach(l -> l.accept(worker, n));
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        String worker = names.get(session.getId());
        if (worker == null) return;
        Wire.Binary b = Wire.binary(message.getPayload());
        switch (b.kind()) {
            case Wire.FRAME -> router.remoteFrame(b.user(), b.payload());
            case Wire.AUDIO -> {
                short[] samples = new short[b.payload().length / 2];
                ByteBuffer.wrap(b.payload()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
                router.audio(b.user(), samples);
            }
            case Wire.CABLE -> { // a network cable's bytes: to the worker holding the other end, as they are
                String peer = router.peerOf(b.user()), to = peer == null ? null : router.worker(peer);
                if (to != null) sendBinary(to, Wire.binary(Wire.CABLE, peer, b.payload()));
            }
            default -> binaries.forEach(l -> l.accept(worker, b));
        }
    }

    /** Sends a binary frame to a worker (frames for others' Ghosts, cable bytes). */
    public void sendBinary(String worker, byte[] frame) {
        WebSocketSession s = sockets.get(worker);
        if (s == null) return;
        try {
            s.sendMessage(new BinaryMessage(frame));
        } catch (IOException | IllegalStateException e) {
            log.debug("Worker {} missed a frame: {}", worker, e.getMessage());
        }
    }

    CompletableFuture<Wire.Reply> send(String worker, Wire.Call call) {
        CompletableFuture<Wire.Reply> f = new CompletableFuture<>();
        WebSocketSession s = sockets.get(worker);
        if (s == null) {
            f.completeExceptionally(new IllegalStateException("No worker " + worker));
            return f;
        }
        if (call.id() != 0) {
            pending.put(call.id(), f);
            f.orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        }
        try {
            s.sendMessage(new TextMessage(wire.text(call)));
        } catch (IOException | IllegalStateException e) {
            pending.remove(call.id());
            f.completeExceptionally(e);
        }
        if (call.id() == 0) f.complete(new Wire.Reply(0, true, null, 0, null));
        f.whenComplete((r, e) -> pending.remove(call.id())); // answered, failed or timed out
        return f;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String worker = names.remove(session.getId());
        WebSocketSession current = worker == null ? null : sockets.get(worker);
        if (current == null || !current.getId().equals(session.getId())) return; // replaced by a newer one
        sockets.remove(worker);
        List<String> users = router.gone(worker);
        notesInOrder.execute(() -> spots(worker, users.stream()
                .map(u -> new Ghosts.Mark(u, null, 0, 0, null, 0, 0, 0, false)).toList())); // they vanish from every screen
        log.warn("Worker {} went away ({})", worker, status);
        notes.forEach(l -> l.accept(worker, new Wire.Note("gone", null, null)));
    }

    /** ProgressTracker forgot a player here (a reset, an admin's Cable Club setting): so do the workers. */
    @EventListener
    public void forgotten(ProgressTracker.Forgotten f) {
        forget(null, f.userId(), f.all());
    }

    private void forget(String except, String user, boolean all) {
        Wire.Call call = new Wire.Call(0, "forget", user, Map.of("all", all));
        sockets.keySet().stream().filter(w -> !w.equals(except)).forEach(w -> send(w, call));
    }

    /** Where a worker's players stand: the brain's copy (name tags, radar, notes), and every other worker's screens. */
    private void spots(String from, List<Ghosts.Mark> marks) {
        if (marks.isEmpty()) return;
        ghosts.apply(marks);
        Wire.Call call = new Wire.Call(0, "spots", null, Map.of("marks", marks));
        sockets.keySet().stream().filter(w -> !w.equals(from)).forEach(w -> send(w, call));
    }

    private static void close(WebSocketSession s) {
        try {
            s.close(CloseStatus.POLICY_VIOLATION.withReason("Replaced by a newer connection"));
        } catch (IOException ignored) {
            // already gone
        }
    }

    /** Names of the connected workers. */
    public List<String> workers() {
        return List.copyOf(sockets.keySet());
    }
}

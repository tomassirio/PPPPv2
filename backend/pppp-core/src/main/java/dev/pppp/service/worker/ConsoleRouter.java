package dev.pppp.service.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.exception.ForbiddenException;
import dev.pppp.exception.NotFoundException;
import dev.pppp.exception.RateLimitedException;
import dev.pppp.service.PlayerConsoles;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * What brain code calls to reach a player's console, wherever it runs. With pppp.workers.role=all every call runs
 * {@link WorkerOps} in this process; on the brain it goes to the worker holding the console (placement), and a call for
 * a console no worker holds runs here too, against this process's empty PlayerConsoles, so it answers exactly as
 * PlayerConsoles does for a console not in memory.
 */
@Service
public class ConsoleRouter {
    private static final Logger log = LoggerFactory.getLogger(ConsoleRouter.class);
    private final WorkerOps ops;
    private final ObjectMapper json;
    private final Duration timeout;
    private final AtomicLong ids = new AtomicLong();
    /** user -> the worker running their console (brain only). Rebuilt from the workers' hellos; never stored. */
    private final Map<String, String> placement = new ConcurrentHashMap<>();
    /** worker -> the consoles awake on it, as it last said. */
    private final Map<String, Set<String>> awakeOn = new ConcurrentHashMap<>();
    /** worker -> how many consoles it may run awake (0: no cap). */
    private final Map<String, Integer> workers = new ConcurrentHashMap<>();
    /** Sends a call to a worker (set by the brain's WorkerHub); null with role all. */
    private volatile BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> transport;

    private final List<BiConsumer<String, byte[]>> frameListeners = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<String, short[]>> audioListeners = new CopyOnWriteArrayList<>();
    /** (op, nanoseconds) for each call that crossed to a worker and back: the brain's wait. */
    private volatile BiConsumer<String, Long> callTimes = (op, nanos) -> {};
    private final List<Consumer<String>> away = new CopyOnWriteArrayList<>(), idle = new CopyOnWriteArrayList<>(),
            cut = new CopyOnWriteArrayList<>(), lost = new CopyOnWriteArrayList<>();
    /** Network cables between consoles on two workers, both ways: user -> the other end. The brain relays their bytes. */
    private final Map<String, String> cables = new ConcurrentHashMap<>();
    /** This process's consoles (null in unit tests). */
    private final PlayerConsoles consoles;
    /** user -> kinds watched on the brain ("play", "watch", "audio"): told again to a worker that (re)connects. */
    private final Map<String, Set<String>> watching = new ConcurrentHashMap<>();
    /** The last picture from a worker per user: an empty FRAME means "the same again". */
    private final Map<String, byte[]> lastPng = new ConcurrentHashMap<>();

    public ConsoleRouter(WorkerOps ops, ObjectMapper json, PpppProperties props, Screens screens, PlayerConsoles consoles) {
        this.ops = ops;
        this.json = json;
        this.timeout = props.workers().replyTimeout();
        this.consoles = consoles;
        if (props.workers().role() == PpppProperties.Role.ALL) { // in this process: straight from the consoles
            screens.onPng(this::frame);
            consoles.onAudio(this::audio);
        }
    }

    // ---- pictures, sound and who looks at them ----

    /** Every picture drawn on a watched console: (user, png); the same array again: unchanged. */
    public void onFrame(BiConsumer<String, byte[]> listener) {
        frameListeners.add(listener);
    }

    /** Told how long each call to a worker took (op, nanoseconds), replies and timeouts alike. */
    public void onCallTime(BiConsumer<String, Long> listener) {
        callTimes = listener;
    }

    public void onAudio(BiConsumer<String, short[]> listener) {
        audioListeners.add(listener);
    }

    public void frame(String user, byte[] png) {
        frameListeners.forEach(l -> l.accept(user, png));
    }

    /** A FRAME from a worker: an empty payload repeats the last picture (the same array, so senders skip it). */
    public void remoteFrame(String user, byte[] payload) {
        byte[] png = payload.length == 0 ? lastPng.get(user) : payload;
        if (png == null) return;
        lastPng.put(user, png);
        frame(user, png);
    }

    public void audio(String user, short[] samples) {
        audioListeners.forEach(l -> l.accept(user, samples));
    }

    /**
     * Someone on the brain starts or stops looking at the player's console: kind "play" (their own /play screen: a
     * console nobody plays on is parked after a while), "watch" (spectators and admins) or "audio".
     */
    public void watching(String user, String kind, boolean on) {
        if (on) watching.computeIfAbsent(user, u -> ConcurrentHashMap.newKeySet()).add(kind);
        else watching.computeIfPresent(user, (u, k) -> {
            k.remove(kind);
            return k.isEmpty() ? null : k;
        });
        if (!on && !watching.containsKey(user)) lastPng.remove(user);
        try {
            call(user, "watching", Map.of("kind", kind, "on", on));
        } catch (RuntimeException e) {
            // its worker is away: the hello when it is back tells it again
        }
    }

    // ---- placement (the brain's WorkerHub) ----

    public void transport(BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> send) {
        this.transport = send;
    }

    /** A worker said hello: what it may run, and what it runs now. */
    public void hello(String worker, int cap, List<String> running) {
        workers.put(worker, cap);
        BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> send = transport;
        List<String> kept = new ArrayList<>();
        for (String user : running) {
            String other = placement.get(user);
            // Running on another live worker too (this one came back after the brain placed them elsewhere): one
            // console per player, so this copy closes (parking it would write over the live one's files).
            if (other != null && !other.equals(worker) && workers.containsKey(other)) {
                if (send != null) send.apply(worker, new Wire.Call(0, "discard", user, null));
                continue;
            }
            placement.put(user, worker);
            kept.add(user);
        }
        running = kept;
        if (send == null) return;
        // A worker that restarted lost who watches what: tell it again (no reply needed: id 0).
        for (String user : running) {
            for (String kind : watching.getOrDefault(user, Set.of()))
                send.apply(worker, new Wire.Call(0, "watching", user, Map.of("kind", kind, "on", true)));
        }
    }

    /** A worker's socket closed: its players run nowhere now. Returns them. */
    public List<String> gone(String worker) {
        workers.remove(worker);
        awakeOn.remove(worker);
        List<String> users = placement.entrySet().stream().filter(e -> e.getValue().equals(worker)).map(Map.Entry::getKey).toList();
        users.forEach(placement::remove);
        // Cables into them are cut: the far ends come out (off this thread: it is the closed socket's).
        users.stream().filter(cables::containsKey).forEach(u -> Thread.ofVirtual().start(() -> remote("cut", u)));
        if (!users.isEmpty()) Thread.ofVirtual().start(() -> users.forEach(u -> lost.forEach(l -> l.accept(u))));
        return users;
    }

    /** The worker running the player's console went away (a restart, a crash): the next open boots it elsewhere. */
    public void onLost(Consumer<String> listener) {
        lost.add(listener);
    }

    public void unplace(String user) {
        placement.remove(user);
    }

    /** The worker running the player's console, or null. */
    public String worker(String user) {
        return placement.get(user);
    }

    public Set<String> workers() {
        return Set.copyOf(workers.keySet());
    }

    /** The worker a console not running anywhere boots on: the one running the fewest. */
    /**
     * The worker a console boots on: among those with room (fewer awake than their pppp.consoles.max, 0 = no cap), the
     * one with the fewest awake, then the fewest in memory. ConsolesFullException when every one is full.
     */
    String choose() {
        if (workers.isEmpty()) throw new IllegalStateException("No Game Boy is reachable right now");
        Map<String, Long> held = new HashMap<>();
        placement.values().forEach(w -> held.merge(w, 1L, Long::sum));
        return workers.entrySet().stream()
                .filter(w -> w.getValue() <= 0 || awakeOn(w.getKey()) < w.getValue())
                .min(Comparator.<Map.Entry<String, Integer>>comparingLong(w -> awakeOn(w.getKey()))
                        .thenComparingLong(w -> held.getOrDefault(w.getKey(), 0L)))
                .map(Map.Entry::getKey)
                .orElseThrow(() -> new ConsolesFullException("All Game Boys are in use; one frees up when someone stops playing"));
    }

    private long awakeOn(String worker) {
        return awakeOn.getOrDefault(worker, Set.of()).size();
    }

    // ---- what brain code calls: PlayerConsoles' methods, wherever the console runs ----

    public void open(String user) {
        call(user, "open", null);
    }

    public void leave(String user) {
        call(user, "leave", null);
    }

    public void touch(String user) {
        call(user, "touch", null);
    }

    public void hold(String user, Button button, boolean down) {
        call(user, "hold", Map.of("button", button.name(), "down", down));
    }

    public void releaseAll(String user) {
        call(user, "releaseAll", null);
    }

    public void press(String user, String command, int repeat) {
        call(user, "press", Map.of("command", command, "repeat", repeat));
    }

    public void pin(String user, boolean on) {
        call(user, "pin", Map.of("on", on));
    }

    public void reset(String user) {
        call(user, "reset", null);
    }

    public void discard(String user) {
        call(user, "discard", null);
    }

    public boolean close(String user) {
        return Boolean.TRUE.equals(call(user, "close", null));
    }

    public boolean snapshot(String user) {
        return Boolean.TRUE.equals(call(user, "snapshot", null));
    }

    public void setSpeed(String user, double speed) {
        call(user, "setSpeed", Map.of("speed", speed));
    }

    public void pickSprite(String user, String key, String color) {
        Map<String, Object> args = new HashMap<>(); // either may be null
        args.put("key", key);
        args.put("color", color);
        call(user, "pickSprite", args);
    }

    /** Plugs the cable between two consoles (on one worker until the network cable: Phase 2). */
    /**
     * Plugs a link cable. Consoles on one worker (or in this process) get the lockstep cable; on two workers, a
     * network cable each, whose bytes the brain relays ({@link #peerOf}).
     */
    public void link(String a, String b) {
        String wa = worker(a), wb = worker(b);
        if (transport == null || wa == null || wb == null || wa.equals(wb)) {
            call(a, "link", Map.of("peer", b));
            return;
        }
        PlayerConsoles.CableEnd endA = call(a, "cableEnd", null, PlayerConsoles.CableEnd.class),
                endB = call(b, "cableEnd", null, PlayerConsoles.CableEnd.class);
        cables.put(a, b);
        cables.put(b, a);
        try {
            call(a, "plugNetwork", end(b, endB));
            call(b, "plugNetwork", end(a, endA));
        } catch (RuntimeException e) {
            unlink(a);
            throw e;
        }
    }

    private static Map<String, Object> end(String peer, PlayerConsoles.CableEnd e) {
        Map<String, Object> args = new HashMap<>(); // sprite and color may be null
        args.put("peer", peer);
        args.put("sprite", e.sprite());
        args.put("color", e.color());
        return args;
    }

    /** Pulls the player's cable (both ends) and parks the consoles. Returns who was at the other end, or null. */
    public String unlink(String user) {
        String peer = cables.remove(user);
        if (peer == null) return (String) call(user, "unlink", null);
        cables.remove(peer);
        for (String end : List.of(user, peer)) {
            try {
                call(end, "unlink", null);
            } catch (RuntimeException e) {
                log.debug("Unplugging {}: {}", end, e.getMessage());
            }
        }
        return peer;
    }

    /** The other end of the player's network cable (on another worker), or null. */
    public String peerOf(String user) {
        return cables.get(user);
    }

    /** A network cable came out by itself: the peer went silent, or its worker went away. */
    public void onCut(Consumer<String> listener) {
        cut.add(listener);
        if (consoles != null) consoles.onCut(listener);
    }

    public byte[] readBytes(String user, int address, int length) {
        return call(user, "readBytes", Map.of("address", address, "length", length), byte[].class);
    }

    /** The console as its worker sees it, or null when it is not in memory anywhere. */
    public ConsoleStatus status(String user) {
        return call(user, "status", null, ConsoleStatus.class);
    }

    public boolean isAwake(String user) {
        ConsoleStatus s = status(user);
        return s != null && s.awake();
    }

    public String linkedWith(String user) {
        String peer = cables.get(user);
        if (peer != null) return peer;
        ConsoleStatus s = status(user);
        return s == null ? null : s.linkedWith();
    }

    public Double speed(String user) {
        ConsoleStatus s = status(user);
        return s == null ? null : s.speed();
    }

    public Double measuredSpeed(String user) {
        ConsoleStatus s = status(user);
        return s == null ? null : s.measuredSpeed();
    }

    public EmulatorHost.Timing timing(String user) {
        ConsoleStatus s = status(user);
        return s == null ? null : s.timing();
    }

    public long serialBits(String user) {
        ConsoleStatus s = status(user);
        return s == null ? -1 : s.serialBits();
    }

    /** Consoles in memory, on every worker (or here). */
    /** A worker's awake consoles changed. */
    public void awake(String worker, Set<String> users) {
        awakeOn.put(worker, Set.copyOf(users));
    }

    /** Consoles playing now (not paused), everywhere. */
    public Set<String> awake() {
        if (transport == null) return consoles.awake();
        Set<String> all = new HashSet<>();
        awakeOn.values().forEach(all::addAll);
        return all;
    }

    public Set<String> running() {
        return transport == null ? consoles.running() : Set.copyOf(placement.keySet());
    }

    public List<PlayerConsoles.Session> sessions() {
        List<PlayerConsoles.Session> out = new ArrayList<>();
        for (Object list : everywhere("sessions", List.class))
            for (Object s : (List<?>) list) out.add(json.convertValue(s, PlayerConsoles.Session.class));
        return out;
    }

    public int history() {
        return everywhere("history", Integer.class).stream().findFirst().orElse(0);
    }

    /** A console stopped (paused and parked): wherever it ran. */
    public void onAway(Consumer<String> listener) {
        away.add(listener);
        if (consoles != null) consoles.onAway(listener);
    }

    public void onIdle(Consumer<String> listener) {
        idle.add(listener);
        if (consoles != null) consoles.onIdle(listener);
    }

    /** A worker's note "away" / "idle". */
    public void remote(String kind, String user) {
        if (kind.equals("cut")) {
            String peer = cables.remove(user);
            if (peer == null) return;
            cables.remove(peer);
            try {
                call(peer, "unlink", null); // the far end, still plugged
            } catch (RuntimeException e) {
                log.debug("Unplugging {}: {}", peer, e.getMessage());
            }
            cut.forEach(l -> l.accept(user));
            return;
        }
        (kind.equals("away") ? away : idle).forEach(l -> l.accept(user));
    }

    // ---- calls ----

    /** Runs op for the player's console and returns its value; a failure is rethrown as the exception it was. */
    public Object call(String user, String op, Map<String, Object> args) {
        Wire.Call call = new Wire.Call(ids.incrementAndGet(), op, user, args == null ? Map.of() : args);
        BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> send = transport;
        String worker = user == null ? null : placement.get(user);
        boolean placing = send != null && worker == null && "open".equals(op);
        if (placing) {
            worker = choose();
            placement.put(user, worker);
        }
        Wire.Reply reply;
        try {
            if (send == null || worker == null) reply = ops.run(call);
            else {
                long start = System.nanoTime();
                try {
                    reply = await(send.apply(worker, call));
                } finally {
                    callTimes.accept(op, System.nanoTime() - start);
                }
            }
        } catch (RuntimeException e) {
            if (placing) placement.remove(user, worker);
            throw e;
        }
        if (placing && !reply.ok()) placement.remove(user, worker); // booted nowhere
        if (placing && reply.ok()) { // its new worker learns who already looks at it
            for (String kind : watching.getOrDefault(user, Set.of()))
                send.apply(worker, new Wire.Call(0, "watching", user, Map.of("kind", kind, "on", true)));
        }
        return unwrap(reply);
    }

    /** As {@link #call(String, String, Map)}, the value converted (it crossed the socket as JSON). */
    public <T> T call(String user, String op, Map<String, Object> args, Class<T> type) {
        Object v = call(user, op, args);
        return v == null ? null : json.convertValue(v, type);
    }

    /** Runs op on every worker (or here with role all), the values in a list. */
    public <T> List<T> everywhere(String op, Class<T> type) {
        BiFunction<String, Wire.Call, CompletableFuture<Wire.Reply>> send = transport;
        List<T> out = new ArrayList<>();
        if (send == null) {
            Object v = unwrap(ops.run(new Wire.Call(ids.incrementAndGet(), op, null, Map.of())));
            if (v != null) out.add(json.convertValue(v, type));
            return out;
        }
        for (String w : workers()) {
            Object v = unwrap(await(send.apply(w, new Wire.Call(ids.incrementAndGet(), op, null, Map.of()))));
            if (v != null) out.add(json.convertValue(v, type));
        }
        return out;
    }

    private Wire.Reply await(CompletableFuture<Wire.Reply> reply) {
        try {
            return reply.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            throw new IllegalStateException("Game Boy not answering");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Game Boy not answering");
        }
    }

    private static Object unwrap(Wire.Reply r) {
        if (r.ok()) return r.value();
        String d = r.detail();
        throw switch (r.status()) {
            case 400 -> new IllegalArgumentException(d);
            case 403 -> new ForbiddenException(d);
            case 404 -> new NotFoundException(d);
            case 429 -> new RateLimitedException(d);
            case WorkerOps.FULL -> new ConsolesFullException(d);
            case 409 -> new IllegalStateException(d);
            default -> new IllegalStateException(d == null ? "Game Boy failed" : d);
        };
    }
}

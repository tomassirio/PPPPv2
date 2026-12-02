package dev.pppp.realtime;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.model.LinkState.SessionEvent;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.UserRevokedEvent;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.Handoff;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.Bloodstains;
import dev.pppp.service.game.NoteService;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

/**
 * /ws/screen: the signed-in player's own console, every second emulated frame as a PNG binary message.
 * Connecting wakes the console; closing the player's last socket leaves it running (PlayerConsoles.leave: it pauses
 * after an hour untouched). Each socket has a one-frame
 * handoff, so a slow client just skips frames; nothing here blocks an emulator thread.
 * Before a frame whose players changed (and to a socket that just connected) goes a text message,
 * {"ghosts": [{"user", "x", "y"}]}: the player (first) and each ghost's sprite top left in screen pixels, for the
 * browser's name labels and chat bubbles (Ghosts.onScreen); "radar": the players on the map off screen but near
 * (Ghosts.radar, same shape); "notes": the notes in view (NoteService.visible); and
 * "stains": the bloodstains in view (Bloodstains.visible).
 * The handshake goes through the normal security chain (ROLE_PLAYER), so the principal is the Authentication.
 */
@Component
public class ScreenWebSocketHandler extends AbstractWebSocketHandler {
    /** Closing code for a player who has not picked a game yet. */
    static final CloseStatus NO_GAME = new CloseStatus(4409, "Pick a game first");
    /** pppp.consoles.max are running: the page says so and keeps trying. */
    static final CloseStatus FULL = new CloseStatus(4429, "All Game Boys are in use");
    /** Closing code when the console stopped under an open tab (nobody touched it, an admin closed it or reset the
     * run; PlayerConsoles.onAway): the page says so and waits for Continue instead of reconnecting. */
    static final CloseStatus AWAY = new CloseStatus(4408, "Paused while you were away");
    /** The worker running the console went away: the page reconnects, and the console boots again on another. */
    static final CloseStatus RESTARTING = new CloseStatus(4503, "Game Boy restarting");

    private record Frame(byte[] png, List<Ghosts.OnScreen> ghosts, List<Ghosts.OnScreen> radar, List<NoteService.Shown> notes, List<Bloodstains.Shown> stains) {}

    /** players: the frame's players as the text message; a socket sends it only when it differs from its last. */
    private record Out(String players, byte[] png) {}

    private record Viewer(Handoff<Frame> encoder, Map<WebSocketSession, Handoff<Out>> sockets) {}

    private final Map<String, Viewer> viewers = new ConcurrentHashMap<>();
    private final ObjectMapper json;

    /** How long a /play visit lasts: one screen socket, open to close. */
    private final io.micrometer.core.instrument.Timer visits;

    private final ConsoleRouter router;

    ScreenWebSocketHandler(ConsoleRouter router, Ghosts ghosts, NoteService notes, Bloodstains stains, ObjectMapper json,
                           io.micrometer.core.instrument.MeterRegistry meters) {
        visits = io.micrometer.core.instrument.Timer.builder("pppp_play_session").description("How long a /play visit lasts")
                .serviceLevelObjectives(java.time.Duration.ofMinutes(1), java.time.Duration.ofMinutes(5),
                        java.time.Duration.ofMinutes(15), java.time.Duration.ofMinutes(30), java.time.Duration.ofHours(1),
                        java.time.Duration.ofHours(2), java.time.Duration.ofHours(4))
                .register(meters);
        this.router = router;
        this.json = json;
        // Encoded once per console where it runs (Screens); here only the name tags and such are added.
        router.onFrame((userId, png) -> {
            Viewer v = viewers.get(userId);
            if (v != null) v.encoder().offer(new Frame(png, ghosts.onScreen(userId), ghosts.radar(userId), notes.visible(userId), stains.visible(userId)));
        });
        // Shut down for inactivity: the player's screens close with AWAY, so the page says so instead of reconnecting.
        // The console stopped (paused and parked): its screens close with AWAY. Removing the viewer happens in a
        // compute on its key, as adding a socket does (afterConnectionEstablished), so a socket is either closed here
        // or lands in a fresh viewer; a console resumed meanwhile (someone just opened it) keeps its screens. No lock
        // of ours: this runs inside idle(), also from LinkService while it holds its own lock. The closes run on a
        // virtual thread so a slow client cannot hold anyone up.
        router.onLost(userId -> {
            List<WebSocketSession> closing = new java.util.ArrayList<>();
            viewers.computeIfPresent(userId, (id, v) -> {
                closing.addAll(v.sockets().keySet());
                v.sockets().clear();
                return null;
            });
            closing.forEach(s -> close(s, RESTARTING));
        });
        router.onAway(userId -> {
            List<WebSocketSession> closing = new java.util.ArrayList<>();
            viewers.computeIfPresent(userId, (id, v) -> {
                if (router.isAwake(id)) return v;
                closing.addAll(v.sockets().keySet());
                v.sockets().clear();
                return null;
            });
            if (!closing.isEmpty()) Thread.ofVirtual().start(() -> {
                router.watching(userId, "play", false);
                closing.forEach(s -> close(s, AWAY));
            });
        });
    }

    @Override
    public synchronized void afterConnectionEstablished(WebSocketSession session) {
        session.getAttributes().put("openedAt", System.nanoTime());
        String userId = userId(session);
        Object[] sent = {null, null}; // the players text and picture this socket last got; only its handoff's thread touches it
        viewers.compute(userId, (id, v) -> {
            if (v == null) {
                Map<WebSocketSession, Handoff<Out>> sockets = new ConcurrentHashMap<>();
                v = new Viewer(new Handoff<>(1, frame -> {
                    Out out = new Out(ghostsJson(frame.ghosts(), frame.radar(), frame.notes(), frame.stains()), frame.png());
                    sockets.values().forEach(slot -> slot.offer(out));
                }), sockets);
            }
            v.sockets().put(session, new Handoff<>(1, out -> send(session, out, sent)));
            return v;
        });
        router.watching(userId, "play", true); // pictures start, and the unwatched sweep leaves it running
        try {
            router.open(userId);
        } catch (ConsolesFullException e) {
            close(session, FULL);
            return;
        } catch (RuntimeException e) { // no game picked, or its ROM is gone
            close(session, NO_GAME);
            return;
        }
        // The console went idle between registering and opening (onAway took this socket, closing it with AWAY):
        // open() just resumed it; with no screen left it simply keeps running, as after any leave.
        Viewer v = viewers.get(userId);
        if (v == null || !v.sockets().containsKey(session)) {
            if (!viewers.containsKey(userId) && router.linkedWith(userId) == null) router.leave(userId);
        }
    }

    private String ghostsJson(List<Ghosts.OnScreen> ghosts, List<Ghosts.OnScreen> radar, List<NoteService.Shown> notes,
                              List<Bloodstains.Shown> stains) {
        try {
            return json.writeValueAsString(Map.of("ghosts", ghosts, "radar", radar, "notes", notes, "stains", stains));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void send(WebSocketSession session, Out out, Object[] sent) {
        if (!session.isOpen()) return;
        try {
            if (!out.players().equals(sent[0])) {
                session.sendMessage(new TextMessage(out.players()));
                sent[0] = out.players();
            }
            if (out.png() != sent[1]) { // the same array: the picture did not change since this socket got it
                session.sendMessage(new BinaryMessage(out.png()));
                sent[1] = out.png();
            }
        } catch (IOException | IllegalStateException e) {
            close(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    @Override
    public synchronized void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (session.getAttributes().get("openedAt") instanceof Long at) visits.record(System.nanoTime() - at, java.util.concurrent.TimeUnit.NANOSECONDS);
        String userId = userId(session);
        boolean[] last = {false};
        viewers.computeIfPresent(userId, (id, v) -> {
            if (v.sockets().remove(session) == null || !v.sockets().isEmpty()) return v;
            last[0] = true;
            return null;
        });
        if (!last[0]) return;
        router.watching(userId, "play", false);
        // A linked player who went to another tab keeps their console running and the cable in: the partner's
        // game runs in step with it, until the session ends (below).
        // A closed browser: LinkService ends the session after a minute with no events socket.
        if (router.linkedWith(userId) == null) router.leave(userId);
    }

    /** A link session ended: whoever of the pair is not watching their screen has left (still running). No lock of ours. */
    @EventListener
    public void onLinkEnded(LiveEvent event) {
        if (!(event.payload() instanceof SessionEvent s) || !"ENDED".equals(s.status())) return;
        for (String id : List.of(s.a(), s.b())) {
            if (!viewers.containsKey(id)) router.leave(id);
        }
    }

    /** Whether the player has their screen open in some tab. */
    public boolean watching(String userId) {
        return viewers.containsKey(userId);
    }

    @EventListener
    public void onUserRevoked(UserRevokedEvent event) {
        closeSessionsOf(viewers.values().stream().flatMap(v -> v.sockets().keySet().stream()).toList(), event.userId());
    }

    static String userId(WebSocketSession session) {
        return CurrentUser.id((Authentication) session.getPrincipal());
    }

    static void closeSessionsOf(java.util.Collection<WebSocketSession> sessions, String userId) {
        sessions.stream()
                .filter(s -> s.getPrincipal() instanceof Authentication auth && CurrentUser.id(auth).equals(userId))
                .forEach(s -> close(s, CloseStatus.POLICY_VIOLATION));
    }

    static void close(WebSocketSession session, CloseStatus status) {
        try {
            session.close(status);
        } catch (IOException ignored) {
            // already gone
        }
    }

    /** Open /ws/screen sockets (metrics). */
    public int sockets() {
        return viewers.values().stream().mapToInt(v -> v.sockets().size()).sum();
    }
}

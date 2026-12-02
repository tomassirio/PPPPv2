package dev.pppp.realtime;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.model.LinkState.SessionEvent;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.UserRevokedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.service.Handoff;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.service.worker.ConsoleRouter;
import dev.pppp.service.game.Ghosts;
import dev.pppp.service.game.Bloodstains;
import dev.pppp.service.game.NoteService;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import dev.pppp.model.UserSessionsEndedEvent;
import dev.pppp.security.CurrentUser;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

/**
 * /ws/watch/{userId}: another player's screen, for spectators of a link battle or trade. Only while that player is
 * linked: otherwise, and when their session ends, the socket closes with NOT_LINKED. Admins may watch anyone whose
 * console is running (the admin player page); theirs closes with NOT_PLAYING when it stops. Read only: it never wakes,
 * pauses or parks the console, and anything a spectator sends is ignored (their buttons only ever reach their own
 * console). PNG frames as in /ws/screen, and the same text message before a frame whose players or notes changed
 * (what the watched player sees: name tags, chat bubbles, notes), without sound.
 */
@Component
public class WatchWebSocketHandler extends AbstractWebSocketHandler {
    /** Closing code when the watched player is not (or no longer) linked. */
    static final CloseStatus NOT_LINKED = new CloseStatus(4404, "Not in a link session");
    /** Closing code for an admin when the watched player's console is not (or no longer) running. */
    static final CloseStatus NOT_PLAYING = new CloseStatus(4410, "Not playing right now");

    /** players: the watched player's name tags and notes as /ws/screen's text message. */
    private record Frame(byte[] png, String players) {}

    private record Out(String players, byte[] png) {}

    private record Watched(Handoff<Frame> encoder, Map<WebSocketSession, Handoff<Out>> sockets) {}

    /** By the watched player's id. */
    private final Map<String, Watched> watched = new ConcurrentHashMap<>();
    private final PlayerConsoles consoles;

    private final PpppProperties.Features features;

    private final ConsoleRouter router;

    WatchWebSocketHandler(PlayerConsoles consoles, ConsoleRouter router, Ghosts ghosts, NoteService notes, Bloodstains stains, ObjectMapper json,
                          PpppProperties props) {
        this.features = props.flags();
        this.consoles = consoles;
        this.router = router;
        router.onFrame((userId, png) -> {
            Watched w = watched.get(userId);
            if (w == null) return;
            try {
                w.encoder().offer(new Frame(png, json.writeValueAsString(Map.of("ghosts", ghosts.onScreen(userId), "radar", ghosts.radar(userId), "notes", notes.visible(userId), "stains", stains.visible(userId)))));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException(e);
            }
        });
        // The console stopped (paused and parked, see PlayerConsoles.onAway): admins watching it are told (they
        // retry). Closed on a virtual thread: this runs inside idle(), sometimes under LinkService's lock.
        consoles.onAway(userId -> {
            Watched w = watched.get(userId);
            if (w == null) return;
            List<WebSocketSession> admins = w.sockets().keySet().stream().filter(WatchWebSocketHandler::admin).toList();
            if (!admins.isEmpty()) Thread.ofVirtual().start(() -> admins.forEach(ws -> ScreenWebSocketHandler.close(ws, NOT_PLAYING)));
        });
    }

    private static boolean admin(WebSocketSession session) {
        return session.getPrincipal() instanceof Authentication a && CurrentUser.isAdmin(a);
    }

    /** A role change or sign-out everywhere: their watch sockets close, so a demoted admin stops watching. */
    @EventListener
    public void onSessionsEnded(UserSessionsEndedEvent event) {
        ScreenWebSocketHandler.closeSessionsOf(
                watched.values().stream().flatMap(w -> w.sockets().keySet().stream()).toList(), event.userId());
    }

    @Override
    public synchronized void afterConnectionEstablished(WebSocketSession session) {
        String target = target(session);
        if (target == null) {
            ScreenWebSocketHandler.close(session, NOT_LINKED);
            return;
        }
        if (!admin(session) && !features.on(Feature.SPECTATING)) { // admins can always watch
            ScreenWebSocketHandler.close(session, NOT_LINKED);
            return;
        }
        if (consoles.linkedWith(target) == null) {
            if (!admin(session)) {
                ScreenWebSocketHandler.close(session, NOT_LINKED);
                return;
            }
            if (!consoles.isAwake(target)) {
                ScreenWebSocketHandler.close(session, NOT_PLAYING);
                return;
            }
        }
        Watched w = watched.computeIfAbsent(target, id -> {
            Map<WebSocketSession, Handoff<Out>> sockets = new ConcurrentHashMap<>();
            return new Watched(new Handoff<>(1, frame -> {
                Out out = new Out(frame.players(), frame.png());
                sockets.values().forEach(slot -> slot.offer(out));
            }), sockets);
        });
        Object[] sent = {null, null}; // the players message and picture this socket last got; only its handoff's thread touches it
        w.sockets().put(session, new Handoff<>(1, out -> send(session, out, sent)));
        router.watching(target, "watch", true);
        // It may have stopped between the check above and now (onAway missed this socket).
        if (admin(session) && consoles.linkedWith(target) == null && !consoles.isAwake(target)) {
            ScreenWebSocketHandler.close(session, NOT_PLAYING);
        }
    }

    @Override
    public synchronized void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String target = target(session);
        Watched w = target == null ? null : watched.get(target);
        if (w == null) return;
        w.sockets().remove(session);
        if (w.sockets().isEmpty() && watched.remove(target) != null) router.watching(target, "watch", false);
    }

    /** The cable came out: everyone watching either player is told so. */
    @EventListener
    public void onLinkEnded(LiveEvent event) {
        if (!(event.payload() instanceof SessionEvent s) || !"ENDED".equals(s.status())) return;
        for (String id : List.of(s.a(), s.b())) {
            Watched w = watched.get(id);
            // Admins keep watching while the console runs on.
            if (w != null) List.copyOf(w.sockets().keySet()).stream().filter(ws -> !admin(ws))
                    .forEach(ws -> ScreenWebSocketHandler.close(ws, NOT_LINKED));
        }
    }

    @EventListener
    public void onUserRevoked(UserRevokedEvent event) {
        ScreenWebSocketHandler.closeSessionsOf(
                watched.values().stream().flatMap(w -> w.sockets().keySet().stream()).toList(), event.userId());
    }

    /** The watched player's id: the last path segment, lower-cased as user ids are. */
    static String target(WebSocketSession session) {
        if (session.getUri() == null) return null;
        String path = session.getUri().getRawPath();
        String last = path.substring(path.lastIndexOf('/') + 1);
        return last.isEmpty() ? null : URLDecoder.decode(last, StandardCharsets.UTF_8).toLowerCase();
    }

    private static void send(WebSocketSession session, Out out, Object[] sent) {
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
            ScreenWebSocketHandler.close(session, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    /** Open /ws/watch sockets (metrics). */
    public int sockets() {
        return watched.values().stream().mapToInt(w -> w.sockets().size()).sum();
    }
}

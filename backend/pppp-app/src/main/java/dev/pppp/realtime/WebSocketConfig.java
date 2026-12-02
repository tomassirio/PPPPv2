package dev.pppp.realtime;

import dev.pppp.config.PpppProperties;
import dev.pppp.service.LinkService;
import dev.pppp.service.PlayerConsoles;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor;

/** Same-origin only (Spring's default), which blocks cross-site WebSocket hijacking with the session cookie. */
@Configuration
@EnableWebSocket
class WebSocketConfig implements WebSocketConfigurer {
    private final ScreenWebSocketHandler screen;
    private final AudioWebSocketHandler audio;
    private final InputWebSocketHandler input;
    private final EventPublisher events;
    private final WatchWebSocketHandler watch;
    private final WorkerHub workers;
    private final PpppProperties.Role role;

    WebSocketConfig(ScreenWebSocketHandler screen, AudioWebSocketHandler audio, InputWebSocketHandler input, EventPublisher events,
                    WatchWebSocketHandler watch, LinkService link, PlayerConsoles consoles, WorkerHub workers,
                    PpppProperties props) {
        this.workers = workers;
        this.role = props.workers().role();
        this.events = events;
        this.watch = watch;
        link.presence(events::isOnline); // a linked player with no tab open for a minute leaves their session
        this.screen = screen;
        this.audio = audio;
        this.input = input;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(screen, "/ws/screen");
        registry.addHandler(audio, "/ws/audio");
        registry.addHandler(input, "/ws/input");
        registry.addHandler(watch, "/ws/watch/*"); // a linked player's screen, read only
        // Copies the login session id, so signing out closes the socket.
        registry.addHandler(events, "/ws/events").addInterceptors(new HttpSessionHandshakeInterceptor());
        // Console workers; nginx never proxies /internal, and the handshake needs the shared secret.
        if (role == PpppProperties.Role.BRAIN) registry.addHandler(workers, "/internal/worker").addInterceptors(workers.secretCheck());
    }
}

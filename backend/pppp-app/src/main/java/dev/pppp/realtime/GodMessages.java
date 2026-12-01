package dev.pppp.realtime;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.service.ChatService;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * An admin's god message (the admin player page, or /god in chat): GOD_MESSAGE {text, at, user} to that player's tabs
 * only, a copy to admins (shown on that player's screen in the admin views), a line in the admin chat. Not stored.
 */
@Component
public class GodMessages {
    private final EventPublisher events;
    private final ChatService chat;

    private final PpppProperties.Features features;

    public GodMessages(EventPublisher events, ChatService chat, PpppProperties props) {
        this.features = props.features();
        this.events = events;
        this.chat = chat;
    }

    /** IllegalArgumentException (400) for an empty or over-long text; IllegalStateException (409) when they have no tab open. */
    public void send(String adminId, String userId, String text) {
        features.require(Feature.GOD_MESSAGES);
        text = text == null ? "" : text.strip();
        if (text.isEmpty() || text.length() > 200) throw new IllegalArgumentException("A message of 1 to 200 characters");
        String to = userId.toLowerCase(Locale.ROOT);
        var message = Map.of("text", text, "at", System.currentTimeMillis(), "user", to);
        if (!events.publishTo(to, "GOD_MESSAGE", message)) throw new IllegalStateException(to + " has no tab open");
        events.publishToAdmins("GOD_MESSAGE", message);
        chat.postAdmin(adminId + " sent a god message to " + to + ": " + text);
    }
}

package dev.pppp.service;

import dev.pppp.config.PpppProperties;
import dev.pppp.exception.ForbiddenException;
import dev.pppp.exception.NotFoundException;
import dev.pppp.exception.RateLimitedException;
import dev.pppp.model.ChatMessage;
import dev.pppp.model.LiveEvent;
import dev.pppp.repository.ChatRepository;
import dev.pppp.service.game.Ghosts;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Chat rules: length, mutes, one message per second; delivered over /ws/events. Other workstreams call postSystem. */
@Service
public class ChatService {
    /** The reactions players can pick; the frontend draws each as a Pikachu face, in this order. */
    public static final List<String> REACTIONS = List.of("like", "love", "haha", "wow", "sad", "angry");
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatRepository repo;
    private final ApplicationEventPublisher events;
    private final Ghosts ghosts;
    private final PpppProperties.Chat limits;

    public ChatService(ChatRepository repo, ApplicationEventPublisher events, Ghosts ghosts, PpppProperties props) {
        this.limits = props.chat();
        this.repo = repo;
        this.events = events;
        this.ghosts = ghosts;
    }

    public ChatMessage send(String userId, String displayName, String text) {
        text = text == null ? "" : text.strip();
        // Lines starting with "/" are chat commands' (/me, /roll ...): only the server writes those (postCommand).
        if (text.startsWith("/")) throw new IllegalArgumentException("Unknown command: try /help");
        return postCommand(userId, displayName, text);
    }

    /**
     * A USER line a chat command writes for the player (ChatCommandController: "/me waves", "/roll 17 d20"), with
     * plain chat's rules: length, mute, one per second.
     */
    public ChatMessage postCommand(String userId, String displayName, String text) {
        if (text.isEmpty() || text.length() > limits.maxLength()) {
            throw new IllegalArgumentException("Message must be 1 to " + limits.maxLength() + " characters");
        }
        speakSlot(userId);
        return store(userId, displayName, text, "USER");
    }

    /** Throws unless the player may say something now: not muted, one line per second (chat and whispers). */
    public void speakSlot(String userId) {
        if (isMuted(userId)) throw new ForbiddenException("You are muted");
        if (!repo.tryAcquireSendSlot(userId, limits.messageEvery())) {
            throw new RateLimitedException("One message per second");
        }
    }

    /** A SYSTEM message everyone sees. Stored in chat:stream, published as CHAT_MESSAGE. Never throws. */
    public void postSystem(String text) {
        post(text, "SYSTEM");
    }

    /** An ADMIN message: console and moderation notices only admins see, in history and live. Never throws. */
    public void postAdmin(String text) {
        post(text, "ADMIN");
    }

    private void post(String text, String kind) {
        try {
            store("system", "System", text, kind);
        } catch (RuntimeException e) {
            log.warn("Could not post {} message '{}'", kind, text, e);
        }
    }

    /** Newest first, strictly older than {@code before} when given. ADMIN messages only for admins. */
    public List<ChatMessage> history(String before, int limit, boolean admin) {
        if (before != null && !before.matches("\\d+-\\d+")) throw new IllegalArgumentException("Invalid message id");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be 1 to 100");
        if (admin) return repo.newestBefore(before, limit);
        List<ChatMessage> out = new ArrayList<>(limit);
        String cursor = before;
        while (out.size() < limit) { // skip admin lines but still fill the page
            List<ChatMessage> page = repo.newestBefore(cursor, limit);
            for (ChatMessage m : page) {
                if (!"ADMIN".equals(m.kind()) && out.size() < limit) out.add(m);
            }
            if (page.size() < limit) break;
            cursor = page.getLast().id();
        }
        return out;
    }

    /** Sets the user's one reaction to a USER or SYSTEM line (replacing any other), tells browsers via CHAT_REACTION. */
    public Map<String, List<String>> react(String userId, String id, String reaction) {
        if (!REACTIONS.contains(reaction)) throw new IllegalArgumentException("Unknown reaction");
        return changeReaction(userId, id, reaction);
    }

    /** Removes the user's reaction to a line, if any. */
    public Map<String, List<String>> unreact(String userId, String id) {
        return changeReaction(userId, id, null);
    }

    /** A spectator's reaction floating over {@code watched}'s screen on /watch: WATCH_REACTION to everyone, not stored. */
    public void cheer(String userId, String watched, String reaction) {
        if (!REACTIONS.contains(reaction)) throw new IllegalArgumentException("Unknown reaction");
        reactionSlot(userId);
        events.publishEvent(new LiveEvent("WATCH_REACTION",
                Map.of("user", watched.toLowerCase(java.util.Locale.ROOT), "from", userId, "reaction", reaction)));
    }

    /**
     * A wave at a Pib on the sender's screen right now (their ghost): WAVE {user, from} to everyone, not stored. All
     * screens with the sender in view or on the radar draw rings out of them. Chat's mute; once every 5 s per pair.
     */
    public void wave(String userId, String to) {
        String target = to.toLowerCase(Locale.ROOT);
        if (target.equals(userId) || ghosts.onScreen(userId).stream().noneMatch(g -> g.user().equals(target))) {
            throw new IllegalStateException("They are not on your screen");
        }
        if (isMuted(userId)) throw new ForbiddenException("You are muted");
        if (!repo.tryAcquireWaveSlot(userId, target, limits.waveEvery())) throw new RateLimitedException("You just waved");
        events.publishEvent(new LiveEvent("WAVE", Map.of("user", target, "from", userId)));
    }

    public record Prayer(String text, long at) {}

    /**
     * A prayer to god (the admins): 1-200 characters, chat's mute, one per 10 minutes. Kept a week (the last 20, for the
     * admin player page) and logged as an ADMIN chat line. God doesn't have to answer.
     */
    public Prayer pray(String userId, String text) {
        text = text == null ? "" : text.strip();
        if (text.isEmpty() || text.length() > limits.prayerMaxLength()) {
            throw new IllegalArgumentException("A prayer of 1 to " + limits.prayerMaxLength() + " characters");
        }
        if (isMuted(userId)) throw new ForbiddenException("You are muted");
        if (!repo.tryAcquirePraySlot(userId, limits.prayEvery())) {
            long min = Math.max(1, (repo.prayWait(userId).toSeconds() + 59) / 60);
            throw new RateLimitedException("God is listening… try again in " + min + " min");
        }
        long at = System.currentTimeMillis();
        repo.pray(userId, at, text, limits.prayersKept(), limits.prayersFor());
        postAdmin("🙏 " + userId + " prays: " + text);
        return new Prayer(text, at);
    }

    /** The player's prayers of the last week, newest first. */
    public List<Prayer> prayers(String userId) {
        return repo.prayers(userId).stream().map(p -> {
            int bar = p.indexOf('|');
            return new Prayer(p.substring(bar + 1), Long.parseLong(p.substring(0, bar)));
        }).toList();
    }

    /** A reaction anywhere (chat's mute, one per 250 ms): throws when the player may not react now. */
    public void reactionSlot(String userId) {
        if (isMuted(userId)) throw new ForbiddenException("You are muted");
        if (!repo.tryAcquireReactionSlot(userId, limits.reactionEvery())) throw new RateLimitedException("Too many reactions");
    }

    private Map<String, List<String>> changeReaction(String userId, String id, String reaction) {
        if (id == null || !id.matches("\\d+-\\d+")) throw new IllegalArgumentException("Invalid message id");
        String kind = repo.kindOf(id);
        if (kind == null || "ADMIN".equals(kind)) throw new NotFoundException("No such message");
        if (isMuted(userId)) throw new ForbiddenException("You are muted");
        if (!repo.tryAcquireReactionSlot(userId, limits.reactionEvery())) throw new RateLimitedException("Too many reactions");
        if (reaction == null) repo.unreact(id, userId);
        else repo.react(id, userId, reaction);
        Map<String, List<String>> reactions = repo.reactions(id);
        events.publishEvent(new LiveEvent("CHAT_REACTION", Map.of("id", id, "reactions", reactions)));
        return reactions;
    }

    public void delete(String id) {
        if (!repo.delete(id)) throw new NotFoundException("No such message");
        events.publishEvent(new LiveEvent("CHAT_DELETED", Map.of("id", id)));
    }

    /** Removes all SYSTEM and ADMIN lines (players' messages stay), tells browsers via CHAT_CLEARED, logs who did it. */
    public int clearSystem(String adminId) {
        int removed = repo.deleteNonUser();
        events.publishEvent(new LiveEvent("CHAT_CLEARED", Map.of("removed", removed)));
        postAdmin(adminId + " cleared " + removed + " system messages");
        return removed;
    }

    /** Deletes every chat line and reaction, players' included. Mutes stay. Browsers are told by the caller. */
    public void clearAll() {
        repo.clear();
    }

    public void mute(String userId, int minutes) {
        repo.muteUntil(userId, System.currentTimeMillis() + Duration.ofMinutes(minutes).toMillis());
    }

    public void unmute(String userId) {
        repo.unmute(userId);
    }

    /** Active mute expiry in epoch ms, or null; clears an expired mute. */
    public Long mutedUntil(String userId) {
        Long until = repo.mutedUntil(userId);
        if (until == null || until > System.currentTimeMillis()) return until;
        repo.unmute(userId);
        return null;
    }

    private boolean isMuted(String userId) {
        return mutedUntil(userId) != null;
    }

    private ChatMessage store(String userId, String name, String text, String kind) {
        ChatMessage message = repo.append(userId, name, text, kind);
        events.publishEvent(new LiveEvent("CHAT_MESSAGE", message));
        return message;
    }
}

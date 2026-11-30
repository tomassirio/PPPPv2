package dev.pppp.service;

import dev.pppp.model.LiveEvent;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.FeedReactionRepository;
import dev.pppp.service.game.ProgressTracker;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * The chat's six faces on activity feed entries: one per Pib per entry, the same again takes it back, not on your own.
 * An entry's id is its own fields (ScoreEvent.id; the browser builds the same). Only the newest RECENT entries take
 * reactions. Each change goes out as FEED_REACTION {id, reactions: reaction -> user ids}.
 */
@Service
public class FeedReactions {
    static final int RECENT = 100;

    private final ProgressTracker tracker;
    private final FeedReactionRepository repo;
    private final ChatService chat;
    private final ApplicationEventPublisher events;

    public FeedReactions(ProgressTracker tracker, FeedReactionRepository repo, ChatService chat, ApplicationEventPublisher events) {
        this.tracker = tracker;
        this.repo = repo;
        this.chat = chat;
        this.events = events;
    }

    public Map<String, List<String>> react(String userId, String entryId, String reaction) {
        if (!ChatService.REACTIONS.contains(reaction)) throw new IllegalArgumentException("Unknown reaction");
        ScoreEvent entry = tracker.activity(RECENT).stream().filter(e -> id(e).equals(entryId)).findFirst()
                .orElseThrow(() -> new dev.pppp.exception.NotFoundException("No such entry"));
        if (entry.user().equals(userId)) throw new IllegalArgumentException("That is your own");
        chat.reactionSlot(userId);
        repo.react(entryId, userId, reaction.equals(repo.who(entryId).get(userId)) ? null : reaction);
        Map<String, List<String>> now = repo.reactions(entryId);
        events.publishEvent(new LiveEvent("FEED_REACTION", Map.of("id", entryId, "reactions", now)));
        return now;
    }

    /** Entry id -> its reactions, for the newest `limit` entries that have any. */
    public Map<String, Map<String, List<String>>> recent(int limit) {
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        // ponytail: one HGETALL per entry (at most RECENT); pipeline it if the feed page gets slow.
        for (ScoreEvent e : tracker.activity(Math.min(Math.max(limit, 1), RECENT))) {
            Map<String, List<String>> r = repo.reactions(id(e));
            if (!r.isEmpty()) out.put(id(e), r);
        }
        return out;
    }

    /** "at|user|type|detail": the frontend's feedId builds the same. */
    public static String id(ScoreEvent e) {
        return e.at() + "|" + e.user() + "|" + e.type() + "|" + e.detail();
    }
}

package dev.pppp.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Which keyboard key presses each pad button, for one player, as KeyboardEvent.key values (single characters
 * lower-cased: "z", "ArrowUp", "Enter", " "). One key per button; fast: the key that toggles Fast forward, full: the
 * key that toggles full screen, chat: the key that opens a box to write a chat message, scores / activity / chatTab:
 * the keys that switch /play to those panels (null: none).
 */
public record KeyBindings(String up, String down, String left, String right, String a, String b, String start, String select,
                          String fast, String full, String chat, String scores, String activity, String chatTab) {
    /** Arrow keys, Z = A, X = B, Enter = Start, Shift = Select, Space = Fast, F = full screen, M = write a message, 1 = scoreboard,
     * 2 = activity, 3 = chat: until they change it. */
    public static final KeyBindings DEFAULT = new KeyBindings("ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "z", "x", "Enter", "Shift", " ", "f", "m", "1", "2", "3");

    /** Every bound key (Fast's and full screen's too when they have one). */
    public List<String> keys() {
        List<String> out = new ArrayList<>(List.of(up, down, left, right, a, b, start, select));
        if (fast != null) out.add(fast);
        if (full != null) out.add(full);
        if (chat != null) out.add(chat);
        if (scores != null) out.add(scores);
        if (activity != null) out.add(activity);
        if (chatTab != null) out.add(chatTab);
        return out;
    }
}

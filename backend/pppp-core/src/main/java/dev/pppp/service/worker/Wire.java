package dev.pppp.service.worker;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The /internal/worker frames between the brain and a console worker (docs/superpowers/specs/2026-12-01-console-workers-design.md,
 * "The worker socket"). Text: JSON {t: call | reply | note, ...}. Binary: [kind][user id length][user id][payload].
 */
public final class Wire {
    /** Binary kinds: a PNG of the console's screen, 16-bit mono audio samples (little-endian), link cable bytes. */
    public static final byte FRAME = 1, AUDIO = 2, CABLE = 3;

    /** Brain to worker: run op for user (null for ops about the whole worker). id 0: no reply wanted. */
    public record Call(long id, String op, String user, Map<String, Object> args) {}

    /** Worker to brain: the answer to call id; status and detail as the API would answer a failure. */
    public record Reply(long id, boolean ok, Object value, int status, String detail) {}

    /** Worker to brain, unasked: hello, event, away, idle, spots, seen, load, cut. */
    public record Note(String kind, String user, Object data) {}

    public record Binary(byte kind, String user, byte[] payload) {}

    private final ObjectMapper json;

    public Wire(ObjectMapper json) {
        this.json = json;
    }

    public String text(Object message) throws JsonProcessingException {
        ObjectNode n = json.valueToTree(message);
        n.put("t", message instanceof Call ? "call" : message instanceof Reply ? "reply" : "note");
        return json.writeValueAsString(n);
    }

    /** A Call, Reply or Note. */
    public Object read(String text) throws JsonProcessingException {
        ObjectNode n = (ObjectNode) json.readTree(text);
        String t = n.remove("t").asText();
        Class<?> type = switch (t) {
            case "call" -> Call.class;
            case "reply" -> Reply.class;
            default -> Note.class;
        };
        return json.treeToValue(n, type);
    }

    public static byte[] binary(byte kind, String user, byte[] payload) {
        byte[] u = user.getBytes(StandardCharsets.UTF_8);
        if (u.length > 255) throw new IllegalArgumentException("User id too long");
        return ByteBuffer.allocate(2 + u.length + payload.length).put(kind).put((byte) u.length).put(u).put(payload).array();
    }

    public static Binary binary(ByteBuffer frame) {
        byte kind = frame.get();
        byte[] u = new byte[frame.get() & 0xFF];
        frame.get(u);
        byte[] p = new byte[frame.remaining()];
        frame.get(p);
        return new Binary(kind, new String(u, StandardCharsets.UTF_8), p);
    }
}

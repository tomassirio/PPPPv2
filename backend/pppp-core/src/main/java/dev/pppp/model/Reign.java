package dev.pppp.model;

/**
 * A run at #1 on the scoreboard: user was first from {@code from} to {@code to} (epoch ms). current: still first now
 * ({@code to} is the moment it was read).
 */
public record Reign(String user, long from, long to, boolean current) {
    public long ms() {
        return to - from;
    }

    /** This run cut to [start, end), or null when it lies outside. */
    public Reign within(long start, long end) {
        long f = Math.max(from, start), t = Math.min(to, end);
        return t > f ? new Reign(user, f, t, current && to <= end) : null;
    }
}

package dev.pppp.service.worker;

import dev.pppp.service.FrameEncoder;
import dev.pppp.service.Handoff;
import dev.pppp.service.PlayerConsoles;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import org.springframework.stereotype.Service;

/**
 * Pictures of the consoles in this process, encoded once per console (not per viewer) and only for consoles someone
 * watches. Listeners get (user, png) for every frame drawn; the same array again means the picture did not change
 * (FrameEncoder.Last), so senders can skip it but still send what goes with it (name tags).
 */
@Service
public class Screens {
    private final Map<String, Handoff<int[]>> encoders = new ConcurrentHashMap<>();
    private final List<BiConsumer<String, byte[]>> listeners = new CopyOnWriteArrayList<>();

    public Screens(PlayerConsoles consoles) {
        consoles.onFrame((user, pixels) -> {
            Handoff<int[]> e = encoders.get(user);
            if (e != null) e.offer(pixels); // emulator thread: never blocks, drops a frame the encoder is behind on
        });
    }

    public void want(String user, boolean on) {
        if (!on) {
            encoders.remove(user);
            return;
        }
        encoders.computeIfAbsent(user, u -> {
            FrameEncoder.Last last = new FrameEncoder.Last();
            return new Handoff<>(1, pixels -> {
                byte[] png = last.png(pixels);
                listeners.forEach(l -> l.accept(u, png));
            });
        });
    }

    public void onPng(BiConsumer<String, byte[]> listener) {
        listeners.add(listener);
    }
}

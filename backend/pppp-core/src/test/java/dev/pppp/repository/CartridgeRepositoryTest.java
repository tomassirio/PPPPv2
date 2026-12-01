package dev.pppp.repository;

import static org.assertj.core.api.Assertions.assertThat;

import dev.pppp.config.PpppProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CartridgeRepositoryTest {
    @TempDir Path dir;

    @Test
    void historyKeepsTheNewestCopiesOfBoth() throws Exception {
        var files = new CartridgeRepository(PpppProperties.defaults(List.of(), dir));
        Path sav = files.playerBatterySave("a@b.c", "gold"), state = files.playerState("a@b.c", "gold");
        Files.createDirectories(sav.getParent());
        for (int i = 0; i < 5; i++) {
            Files.write(sav, new byte[] {(byte) i});
            Files.write(state, new byte[] {(byte) (10 + i)});
            files.keepHistory("a@b.c", "gold", 3);
            Thread.sleep(2); // a new stamp
        }
        Path history = sav.resolveSibling("history");
        try (Stream<Path> kept = Files.list(history)) {
            List<Path> all = kept.sorted().toList();
            assertThat(all).hasSize(6);
            assertThat(all.stream().filter(p -> p.toString().endsWith(".sav")).map(this::first)).containsExactly(2, 3, 4);
            assertThat(all.stream().filter(p -> p.toString().endsWith(".state")).map(this::first)).containsExactly(12, 13, 14);
        }
        // Back to the oldest kept copy; what it replaces becomes the newest copy (undo).
        var copies = files.history("a@b.c", "gold");
        assertThat(copies).hasSize(3);
        Thread.sleep(2);
        assertThat(files.restore("a@b.c", "gold", copies.getLast().stamp(), 3)).isTrue();
        assertThat(Files.readAllBytes(sav)).containsExactly(2);
        assertThat(Files.readAllBytes(state)).containsExactly(12);
        String undo = files.history("a@b.c", "gold").getFirst().stamp();
        assertThat(Files.readAllBytes(history.resolve("gold-" + undo + ".sav"))).containsExactly(4);
        assertThat(files.restore("a@b.c", "gold", "../../x", 3)).isFalse();

        files.deletePlayerFiles("a@b.c");
        assertThat(history).doesNotExist();
    }

    private int first(Path p) {
        try {
            return Files.readAllBytes(p)[0];
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}

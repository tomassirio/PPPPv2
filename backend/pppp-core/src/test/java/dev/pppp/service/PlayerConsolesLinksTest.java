package dev.pppp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.pppp.config.PpppProperties;
import dev.pppp.repository.CartridgeRepository;
import dev.pppp.repository.PlayerRepository;
import dev.pppp.service.game.Ghosts;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerConsolesLinksTest {
    @TempDir
    Path dir;

    /**
     * Frame hooks read linkedWith on the emulator thread while link/unlink hold the links lock and wait on that very
     * thread (patchRom, EmulatorHost.unlink): a locked read there froze a linked pair mid-trade (2026-12-04).
     */
    @Test
    void linkedWithTakesNoLock() throws Exception {
        PlayerConsoles consoles = new PlayerConsoles(mock(PlayerRepository.class), mock(CartridgeService.class),
                mock(CartridgeRepository.class), mock(Ghosts.class), PpppProperties.defaults(List.of(), dir));
        var field = PlayerConsoles.class.getDeclaredField("links");
        field.setAccessible(true);
        Object links = field.get(consoles);
        synchronized (links) { // as unlink does while it waits for the emulator thread
            var read = CompletableFuture.supplyAsync(() -> consoles.linkedWith("someone"));
            assertThat(read.get(2, TimeUnit.SECONDS)).isNull();
        }
    }
}

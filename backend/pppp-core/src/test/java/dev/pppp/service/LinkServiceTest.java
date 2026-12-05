package dev.pppp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.pppp.config.PpppProperties;
import dev.pppp.repository.LobbyRepository;
import dev.pppp.service.game.ProgressTracker;
import dev.pppp.service.worker.ConsoleRouter;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;

class LinkServiceTest {
    @TempDir
    Path dir;

    /**
     * The brain asks partner on every screen frame, on the thread reading that worker's socket, while sweep holds the
     * lock waiting for that worker's replies: a locked partner stalled a linked pair 5 s at a time (2026-12-05).
     */
    private LinkService link(ConsoleRouter router) {
        return new LinkService(mock(LobbyRepository.class), mock(PlayerConsoles.class), router,
                mock(ProgressTracker.class), mock(AllowlistService.class), mock(ChatService.class),
                mock(ApplicationEventPublisher.class), PpppProperties.defaults(List.of(), dir));
    }

    @Test
    void partnerTakesNoLock() throws Exception {
        LinkService link = link(mock(ConsoleRouter.class));
        synchronized (link) { // as sweep does while it waits for a worker
            var read = CompletableFuture.supplyAsync(() -> link.partner("someone"));
            assertThat(read.get(2, TimeUnit.SECONDS)).isNull();
        }
    }

    /** A worker that does not answer skips its own player this second, not everyone else's checks. */
    @Test
    void oneSilentConsoleDoesNotStopTheSweep() {
        ConsoleRouter router = mock(ConsoleRouter.class);
        when(router.running()).thenReturn(new LinkedHashSet<>(List.of("slow", "fine"))); // the silent one first
        when(router.isAwake("slow")).thenThrow(new IllegalStateException("Game Boy not answering"));
        when(router.isAwake("fine")).thenReturn(true);
        link(router).sweep();
        verify(router).call("fine", "dig.map", null);
    }
}

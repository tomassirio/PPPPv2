package dev.pppp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.pppp.config.PpppProperties;
import dev.pppp.repository.LobbyRepository;
import dev.pppp.service.game.ProgressTracker;
import dev.pppp.service.worker.ConsoleRouter;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;

class LinkServicePartnerTest {
    @TempDir
    Path dir;

    /**
     * The brain asks partner on every screen frame, on the thread reading that worker's socket, while sweep holds the
     * lock waiting for that worker's replies: a locked partner stalled a linked pair 5 s at a time (2026-12-05).
     */
    @Test
    void partnerTakesNoLock() throws Exception {
        LinkService link = new LinkService(mock(LobbyRepository.class), mock(PlayerConsoles.class), mock(ConsoleRouter.class),
                mock(ProgressTracker.class), mock(AllowlistService.class), mock(ChatService.class),
                mock(ApplicationEventPublisher.class), PpppProperties.defaults(List.of(), dir));
        synchronized (link) { // as sweep does while it waits for a worker
            var read = CompletableFuture.supplyAsync(() -> link.partner("someone"));
            assertThat(read.get(2, TimeUnit.SECONDS)).isNull();
        }
    }
}

package dev.pppp.service.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.config.PpppProperties;
import dev.pppp.exception.ConsolesFullException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class ConsoleRouterTest {
    private final WorkerOps local = mock(WorkerOps.class);
    private final ConsoleRouter router = new ConsoleRouter(local, new ObjectMapper(), brainProps(), null, null);
    private static PpppProperties brainProps() {
        PpppProperties d = PpppProperties.defaults(List.of(), Path.of("data"));
        return new PpppProperties(d.admins(), d.dataDir(), d.consoles(), d.link(), d.chat(), d.weekly(), d.days(), d.people(),
                d.cartridges(), d.progress(), d.retention(), d.features(), d.gifts(), d.brand(), d.wonder(), d.nearby(),
                d.printer(), d.rom(), d.konami(), new PpppProperties.Workers(PpppProperties.Role.BRAIN,
                d.workers().brain(), "", d.workers().replyTimeout()), d.mail());
    }

    /** worker -> calls it got; answers ok with value "w:op" unless told otherwise. */
    private final List<String> sent = new ArrayList<>();
    private Wire.Reply answer;

    private void brain() {
        router.transport((worker, call) -> {
            sent.add(worker + ":" + call.op() + ":" + call.user());
            return answer == null ? CompletableFuture.completedFuture(new Wire.Reply(call.id(), true, worker, 0, null))
                    : CompletableFuture.completedFuture(answer);
        });
    }

    @Test
    void oneProcessRunsHere() {
        when(local.run(any())).thenReturn(new Wire.Reply(1, true, "here", 0, null));
        assertThat(router.call("u", "dig.map", null)).isEqualTo("here");
    }

    @Test
    void openPlacesOnTheLeastLoadedWorkerAndLaterCallsFollow() {
        brain();
        router.hello("w1", 6, List.of("a", "b"));
        router.hello("w2", 6, List.of("c"));
        router.call("d", "open", null);
        assertThat(router.worker("d")).isEqualTo("w2");
        assertThat(router.call("d", "dig.map", null)).isEqualTo("w2");
        assertThat(sent).containsExactly("w2:open:d", "w2:dig.map:d");
    }

    @Test
    void aConsoleNoWorkerHoldsAnswersFromHere() {
        brain();
        router.hello("w1", 6, List.of());
        when(local.run(any())).thenReturn(new Wire.Reply(1, false, null, 409, "Your console is not running"));
        assertThatThrownBy(() -> router.call("u", "press", Map.of("command", "a", "repeat", 1)))
                .isInstanceOf(IllegalStateException.class).hasMessage("Your console is not running");
        assertThat(sent).isEmpty();
    }

    @Test
    void failuresComeBackAsTheirException() {
        brain();
        router.hello("w1", 6, List.of("u"));
        answer = new Wire.Reply(1, false, null, WorkerOps.FULL, "All 6 Game Boys are in use");
        assertThatThrownBy(() -> router.call("u", "open", null)).isInstanceOf(ConsolesFullException.class);
        answer = new Wire.Reply(1, false, null, 404, "That is switched off here (dance)");
        assertThatThrownBy(() -> router.call("u", "dance", null)).hasMessage("That is switched off here (dance)");
    }

    @Test
    void aFailedOpenLeavesNothingPlaced() {
        brain();
        router.hello("w1", 6, List.of());
        answer = new Wire.Reply(1, false, null, 409, "Pick a game first");
        assertThatThrownBy(() -> router.call("u", "open", null)).hasMessage("Pick a game first");
        assertThat(router.worker("u")).isNull();
    }

    @Test
    void timesOnlyCallsThatCrossToAWorker() {
        List<String> timed = new ArrayList<>();
        router.onCallTime((op, nanos) -> timed.add(op + (nanos >= 0 ? "" : "?")));
        when(local.run(any())).thenReturn(new Wire.Reply(1, true, "here", 0, null));
        router.call("u", "touch", null); // one process: nothing to wait for
        brain();
        router.hello("w1", 6, List.of("u"));
        router.call("u", "hold", Map.of("button", "A", "down", true));
        assertThat(timed).containsExactly("hold");
    }

    @Test
    void silenceIsGameBoyNotAnswering() {
        router.transport((w, call) -> new CompletableFuture<>());
        router.hello("w1", 6, List.of("u"));
        // replyTimeout is 5 s by default: this test waits it out once.
        assertThatThrownBy(() -> router.call("u", "dig.map", null)).hasMessage("Game Boy not answering");
        verify(local, never()).run(any());
    }

    @Test
    void aReconnectingWorkerHearsWhoWatches() {
        brain();
        router.hello("w1", 6, List.of("u"));
        router.watching("u", "play", true);
        sent.clear();
        router.gone("w1");
        router.hello("w1", 6, List.of("u"));
        assertThat(sent).containsExactly("w1:watching:u");
    }

    @Test
    void anEmptyFrameRepeatsTheLastPicture() {
        List<byte[]> got = new ArrayList<>();
        router.onFrame((u, png) -> got.add(png));
        byte[] png = {1, 2};
        router.remoteFrame("u", png);
        router.remoteFrame("u", new byte[0]);
        assertThat(got).hasSize(2);
        assertThat(got.get(1)).isSameAs(got.get(0));
    }

    @Test
    void aWorkerGoneUnplacesItsPlayers() {
        brain();
        router.hello("w1", 6, List.of("a"));
        router.gone("w1");
        assertThat(router.worker("a")).isNull();
        assertThatThrownBy(() -> router.call("b", "open", null)).hasMessage("No Game Boy is reachable right now");
    }

    @Test
    void theWorkerWithFewestAwakeUnderItsCapWins() {
        brain();
        router.hello("w1", 2, List.of("a", "b"));
        router.hello("w2", 6, List.of("c", "d", "e"));
        router.awake("w1", Set.of("a")); // b is paused: w1 has room for one more
        router.awake("w2", Set.of("c", "d", "e"));
        router.call("f", "open", null);
        assertThat(router.worker("f")).isEqualTo("w1");
        router.awake("w1", Set.of("a", "f")); // now full
        router.call("g", "open", null);
        assertThat(router.worker("g")).isEqualTo("w2");
    }

    @Test
    void everyWorkerFullIsConsolesFull() {
        brain();
        router.hello("w1", 1, List.of("a"));
        router.awake("w1", Set.of("a"));
        assertThatThrownBy(() -> router.call("b", "open", null)).isInstanceOf(ConsolesFullException.class);
        assertThat(router.worker("b")).isNull();
    }

    /** A worker back from a blip still running someone the brain has since opened elsewhere: that copy goes. */
    @Test
    void aSecondCopyOnAnotherWorkerIsDiscarded() {
        brain();
        router.hello("w1", 6, List.of("a"));
        router.hello("w2", 6, List.of("a"));
        assertThat(router.worker("a")).isEqualTo("w1");
        assertThat(sent).contains("w2:discard:a");
    }
}

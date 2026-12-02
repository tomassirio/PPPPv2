package dev.pppp.service.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.pppp.emulator.Button;
import dev.pppp.exception.ConsolesFullException;
import dev.pppp.service.PlayerConsoles;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class WorkerOpsTest {
    private final PlayerConsoles consoles = mock(PlayerConsoles.class);
    private final WorkerOps ops = new WorkerOps(consoles, null, null, null, null, null, null, null);

    @Test
    void runsTheOp() {
        assertThat(ops.run(new Wire.Call(1, "hold", "u", Map.of("button", "A", "down", true))).ok()).isTrue();
        verify(consoles).hold("u", Button.A, true);
        assertThat(ops.run(new Wire.Call(2, "press", "u", Map.of("command", "a", "repeat", 2))).ok()).isTrue();
        verify(consoles).press("u", "a", 2);
    }

    @Test
    void failuresCarryTheirStatus() {
        doThrow(new IllegalStateException("Both consoles must be open to link")).when(consoles).link("u", "v");
        assertThat(ops.run(new Wire.Call(2, "link", "u", Map.of("peer", "v"))))
                .isEqualTo(new Wire.Reply(2, false, null, 409, "Both consoles must be open to link"));
        doThrow(new ConsolesFullException(6)).when(consoles).open("u");
        assertThat(ops.run(new Wire.Call(3, "open", "u", null)).status()).isEqualTo(WorkerOps.FULL);
        assertThat(ops.run(new Wire.Call(4, "nope", "u", Map.of())).status()).isEqualTo(400);
        assertThat(ops.run(new Wire.Call(5, "press", "u", Map.of("command", "a"))).status()).isEqualTo(400);
    }

    @Test
    void statusOfAConsoleNotInMemoryIsNull() {
        when(consoles.running()).thenReturn(Set.of());
        assertThat(ops.run(new Wire.Call(1, "status", "u", null)).value()).isNull();
    }

    @Test
    void watchingIsKept() {
        ops.run(new Wire.Call(0, "watching", "u", Map.of("on", true, "kind", "play")));
        ops.run(new Wire.Call(0, "watching", "u", Map.of("on", true, "kind", "audio")));
        assertThat(ops.watched("u")).isTrue();
        ops.run(new Wire.Call(0, "watching", "u", Map.of("on", false, "kind", "play")));
        assertThat(ops.watched("u")).isFalse();
        assertThat(ops.wants("u", "audio")).isTrue();
    }
}

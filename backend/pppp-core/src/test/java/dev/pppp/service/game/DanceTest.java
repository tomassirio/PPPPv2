package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The dance turns the trainer on screen in a real game: every parked Gold, Silver or Crystal game in the repo's data/
 * (not in git; skipped without them), free in the overworld, looks another way after its facing is written, and the
 * same as before once it is written back.
 */
class DanceTest {
    static Stream<Path> states() throws Exception {
        return PokecenterDigTest.states();
    }

    @ParameterizedTest(allowZeroInvocations = true) // no parked states in data/ (CI): nothing to run
    @MethodSource("states")
    void theTrainerTurnsOnScreen(Path state) throws Exception {
        String cart = state.getFileName().toString().replace(".state", "");
        Path rom = Path.of("../../data/roms").resolve(cart + ".gbc");
        var found = PokecenterDig.game(Files.readAllBytes(rom));
        assumeTrue(found.isPresent(), "not Gold, Silver or Crystal");
        var game = found.get();
        EmulatorHost host = new EmulatorHost();
        host.insert("game", rom, Files.createTempDirectory("dance").resolve("game.sav"));
        AtomicReference<int[]> frame = new AtomicReference<>();
        host.onFrame(pixels -> frame.set(pixels.clone()));
        host.powerOn();
        try {
            host.loadState(Files.readAllBytes(state));
            String why = host.withBus(bus -> PokecenterDig.busy(game, bus));
            for (int i = 0; i < 200 && why != null && !why.equals("nowhere yet"); i++) {
                if (why.equals("busy")) Thread.sleep(20);
                else host.press(Button.B, 6, 30);
                why = host.withBus(bus -> PokecenterDig.busy(game, bus));
            }
            assumeTrue(why == null, state.getParent().getFileName() + ": " + why);
            int start = host.withBus(Dance::facing);
            Thread.sleep(300);
            int[] before = trainer(frame.get());

            int other = Dance.SPIN[(java.util.Arrays.stream(Dance.SPIN).boxed().toList().indexOf(start) + 2) % 4]; // the opposite way
            host.withBus(bus -> {
                Dance.face(bus, other);
                return null;
            });
            Thread.sleep(300);
            // A game parked with a direction held turns the player back by itself: nothing to see there.
            assumeTrue(host.withBus(Dance::facing) == other, state.getParent().getFileName() + ": the game turns them itself");
            assertThat(trainer(frame.get())).as("the trainer turned").isNotEqualTo(before);

            host.withBus(bus -> {
                Dance.face(bus, start);
                return null;
            });
            Thread.sleep(300);
            assertThat(trainer(frame.get())).as("back as it was").isEqualTo(before);
        } finally {
            host.powerOff();
        }
    }

    /**
     * The pixels where the player stands: the screen's middle, 16x24 from (64, 56) of the 160x144 screen (the rest
     * changes on its own: water, flowers).
     */
    private static int[] trainer(int[] screen) {
        int[] out = new int[16 * 24];
        for (int y = 0; y < 24; y++) System.arraycopy(screen, (56 + y) * 160 + 64, out, y * 16, 16);
        return out;
    }
}

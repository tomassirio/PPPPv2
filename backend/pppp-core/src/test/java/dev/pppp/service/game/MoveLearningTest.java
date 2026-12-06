package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Bus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** MoveLearning's patch on the real ROMs in the repo's data/roms (skipped without them), and its frame hook on a fake bus. */
class MoveLearningTest {
    static Stream<Path> roms() throws Exception {
        Path dir = Path.of("../../data/roms");
        if (!Files.isDirectory(dir)) return Stream.of();
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".gbc")).toList().stream();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void callsTheStubs(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        Boolean crystal = MoveLearning.crystal(rom);
        assumeTrue(crystal != null, "not Gold, Silver or Crystal");
        byte[] out = MoveLearning.patch(rom);
        assertThat(out).isNotSameAs(rom);
        int changed = 0;
        for (int i = 0; i < 0x4000; i++) if (rom[i] != out[i]) changed++;
        assertThat(changed).as("bank 0 untouched").isZero();
        // call ASK_STUB and call LEARN_STUB, once each, in bank 1
        assertThat(count(out, new byte[] {(byte) 0xD5, (byte) 0xCD, (byte) 0xC0, 0x7F, (byte) 0xD1})).isEqualTo(1);
        assertThat(count(out, new byte[] {(byte) 0xCD, (byte) 0xE0, 0x7F, 0x77})).isEqualTo(1);
        int putative = (crystal ? MoveLearning.CRYSTAL : MoveLearning.GOLD_SILVER).putative();
        assertThat(out[MoveLearning.LEARN_STUB + 7] & 0xFF | (out[MoveLearning.LEARN_STUB + 8] & 0xFF) << 8)
                .as("the stub loads wPutativeTMHMMove as .learn did").isEqualTo(putative);
        assertThat(MoveLearning.patch(out)).as("patching twice changes nothing").isSameAs(out);
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void hmsCanBeForgotten(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        assumeTrue(MoveLearning.crystal(rom) != null, "not Gold, Silver or Crystal");
        byte[] out = MoveLearning.forgetHms(rom);
        assertThat(out).isNotSameAs(rom);
        // ForgetMove's jr c, .hmmove after call IsHMMove is gone, nothing else changed
        assertThat(count(out, new byte[] {(byte) 0xC1, (byte) 0xD1, 0x7A, 0x38, 0x04})).isZero();
        assertThat(count(out, new byte[] {(byte) 0xC1, (byte) 0xD1, 0x7A, 0x00, 0x00, (byte) 0xE1})).isEqualTo(1);
        int changed = 0;
        for (int i = 0; i < rom.length; i++) if (rom[i] != out[i]) changed++;
        assertThat(changed).isEqualTo(2);
        assertThat(MoveLearning.forgetHms(out)).as("patching twice changes nothing").isSameAs(out);
    }

    @Test
    void hookSeesAskingChoosingClosedAndLearned() {
        byte[] mem = new byte[0x10000];
        byte[] title = "PM_CRYSTAL\0BYTE".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(title, 0, mem, 0x134, title.length);
        mem[0xFF4D] = (byte) 0xFF; // DMG mode: WRAM bank 1
        Bus bus = new Bus() {
            public int getByte(int a) { return mem[a] & 0xFF; }
            public void setByte(int a, int v) { mem[a] = (byte) v; }
        };
        var at = MoveLearning.CRYSTAL;
        int mon = at.party() + 2 * MoveLearning.MON_SIZE;
        mem[at.curPartyMon()] = 2;
        mem[mon] = (byte) 159; // Croconaw
        mem[mon + MoveLearning.MON_LEVEL] = 20;
        byte[] known = {10, 55, 99, 43};
        System.arraycopy(known, 0, mem, mon + MoveLearning.MON_MOVES, 4);
        mem[at.putative()] = 57; // Surf
        List<MoveLearning.Moment> seen = new ArrayList<>();
        var hook = MoveLearning.hook(seen::add);
        hook.accept(bus);
        assertThat(seen).isEmpty();

        mem[at.mark()] = MoveLearning.MAGIC_1;
        mem[at.mark() + 1] = MoveLearning.MAGIC_2;
        hook.accept(bus);
        hook.accept(bus); // nothing new
        System.arraycopy(known, 0, mem, at.putative() - 4, 4); // said yes: the menu
        mem[at.cursor()] = 2;
        hook.accept(bus);
        mem[at.mark()] = 0;
        mem[mon + MoveLearning.MON_MOVES + 1] = 57; // forgot Water Gun
        mem[at.mark() + 2]++;
        hook.accept(bus);

        assertThat(seen).extracting(MoveLearning.Moment::state).containsExactly("asking", "choosing", "learned", "closed");
        assertThat(seen.get(1).cursor()).isEqualTo(1);
        assertThat(seen.get(1).moves()).containsExactly(10, 55, 99, 43);
        assertThat(seen.get(2).move()).isEqualTo(57);
        assertThat(seen.get(2).slot()).isEqualTo(2);
    }

    private static int count(byte[] rom, byte[] what) {
        int n = 0;
        outer:
        for (int i = 0x4000; i + what.length <= 0x8000; i++) {
            for (int j = 0; j < what.length; j++) if (rom[i + j] != what[j]) continue outer;
            n++;
        }
        return n;
    }
}

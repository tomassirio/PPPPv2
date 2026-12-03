package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** PokecenterDig.shortNurse and shortSave on the real ROMs in the repo's data/roms (not in git; skipped without them). */
class NurseTest {
    static Stream<Path> roms() throws Exception {
        Path dir = Path.of("../../data/roms");
        if (!Files.isDirectory(dir)) return Stream.of();
        try (var files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".gbc")).toList().stream();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void healIsShort(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        assumeTrue(PokecenterDig.game(rom).isPresent(), "not Gold, Silver or Crystal");
        byte[] out = PokecenterDig.patch(rom);
        String s = str(out);
        assertThat(s).contains(str(PokecenterDig.text("Heal?", 0x57)), str(PokecenterDig.text("Healing...", 0x57)));
        for (Object[] said : new Object[][] {{"Good morning!", 0x4F, "Welcome to our"}, {"Thank you for", 0x4F, "waiting."}}) {
            int at = str(rom).indexOf(str(PokecenterDig.text(said)));
            while (at >= 0 && PokecenterDig.textRef(rom, at) == null) at = str(rom).indexOf(str(PokecenterDig.text(said)), at + 1);
            assertThat(at).as("written by the nurse script in the original").isNotNegative();
            assertThat(PokecenterDig.textRef(out, at)).as("no longer written").isNull();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void saveIsShort(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        assumeTrue(PokecenterDig.game(rom).isPresent(), "not Gold, Silver or Crystal");
        String s = str(PokecenterDig.patch(rom));
        assertThat(s).contains(str(PokecenterDig.text("Save?", 0x57)), str(PokecenterDig.text("Saving...", 0x57)))
                .doesNotContain(str(PokecenterDig.text("Would you like to", 0x4F, "save the game?")),
                        str(PokecenterDig.text("SAVING", 0x75, " DON")));
        int own = PokecenterDig.ownSaveAsk(rom);
        assertThat(own).as("AskOverwriteSaveFile's .yoursavefile in the original").isNotNegative();
        byte[] out = PokecenterDig.patch(rom);
        assertThat(new byte[] {out[own], out[own + 1]}).as("jr .ok").containsExactly(0x18, 0x0B);
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void fieldMovesAskInOneWord(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        assumeTrue(PokecenterDig.game(rom).isPresent(), "not Gold, Silver or Crystal");
        byte[] out = PokecenterDig.patch(rom);
        String s = str(out);
        for (String ask : new String[] {"Surf?", "Cut?", "Strength?", "Whirlpool?", "Headbutt?", "Rock Smash?", "Waterfall?"}) {
            assertThat(s).contains(str(PokecenterDig.text(ask, 0x57)));
        }
        assertThat(s).doesNotContain(str(PokecenterDig.text("The water is calm.")), str(PokecenterDig.text("This rock looks")),
                str(PokecenterDig.text("A whirlpool is in")), str(PokecenterDig.text("Do you want to use", 0x4F, "WATERFALL?")));
        for (Object[] used : PokecenterDig.USED_TEXTS) {
            int at = PokecenterDig.usedText(rom, used);
            assertThat(at).as("found in the original").isNotNegative();
            assertThat(out[at]).as("says nothing").isEqualTo((byte) 0x50);
        }
        for (Object[] waits : new Object[][] {PokecenterDig.USED_TEXTS[1], PokecenterDig.USED_TEXTS[2]}) { // Surf, Waterfall
            int at = PokecenterDig.usedText(rom, waits);
            int wait = PokecenterDig.waitsAfter(rom, at);
            assertThat(wait).as("writetext; waitbutton in the original").isNotNegative();
            assertThat(out[wait]).as("jumped past").isEqualTo((byte) 0x03);
            assertThat((out[wait + 1] & 0xFF | (out[wait + 2] & 0xFF) << 8)).isEqualTo((wait + 4) % 0x4000 + 0x4000);
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void changingBoxDoesNotAsk(Path file) throws Exception {
        byte[] rom = Files.readAllBytes(file);
        assumeTrue(PokecenterDig.game(rom).isPresent(), "not Gold, Silver or Crystal");
        assertThat(str(PokecenterDig.patch(rom))).contains(str(PokecenterDig.text("Changing to", 0x4F, "Box ", 0x50, 0x09)))
                .doesNotContain(str(PokecenterDig.text("When you change a")));
    }

    private static String str(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1);
    }
}

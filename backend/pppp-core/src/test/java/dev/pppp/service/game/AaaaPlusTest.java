package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * AAAA+: the reward list, and on data/'s Gold, Silver and Crystal (not in git; skipped without them) the patch's bytes,
 * the team's moves by the ROM's own names, and a parked game sent in front of Red: "The pibgrimage is not over..." with his
 * eyes red, his inverted palette, then a battle against a shiny Lv 100 Articuno. Screenshots go to a temp folder.
 */
class AaaaPlusTest {
    private static final Path DATA = Path.of("../../data");

    @Test
    void rewardsInOrderThenNothing() {
        assertThat(AaaaPlus.reward(1)).isEqualTo("Bulbasaur");
        assertThat(AaaaPlus.reward(11)).isEqualTo("Celebi");
        assertThat(AaaaPlus.reward(12)).isNull();
        assertThat(AaaaPlus.reward(0)).isNull();
        assertThat(AaaaPlus.spec("aaaa-plus-3")).isEqualTo(new GiftMon.Spec("Squirtle", 10,
                List.of("Tackle", "Tail Whip", "Bubble", "Withdraw"), false, false));
        assertThat(AaaaPlus.spec("aaaa-plus-12")).isNull();
        assertThat(AaaaPlus.spec("mew")).isNull();
    }

    @Test
    void theTextFitsAndTheFontHasIt() {
        for (byte b : AaaaPlus.SEEN) assertThat(b & 0xFF).isNotEqualTo(0xFF);
        assertThat(AaaaPlus.SEEN.length).isLessThanOrEqualTo(0x40);
    }

    static Stream<Path> roms() throws Exception {
        if (!Files.isDirectory(DATA.resolve("roms"))) return Stream.of();
        try (var files = Files.list(DATA.resolve("roms"))) {
            return files.filter(p -> p.toString().endsWith(".gbc")).sorted().toList().stream();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void patchesRedInTheRealRom(Path rom) throws Exception {
        byte[] original = Files.readAllBytes(rom);
        AaaaPlus.Layout at = AaaaPlus.layout(original);
        assumeTrue(at != null, "not Gold, Silver or Crystal");
        V1Red red = new V1Red();
        byte[] old = red.patch(original);
        byte[] out = red.plus(old);
        assertThat(out).isNotSameAs(old);
        int dvs = at.dvs() + (0x3F - 1) * 2;
        assertThat(new int[] {out[dvs] & 0xFF, out[dvs + 1] & 0xFF}).containsExactly(0xFA, 0xAA);
        int pal = at.palettes() + 0x3F * 4;
        for (int i = 0; i < 4; i++) assertThat((out[pal + i] ^ original[pal + i]) & 0xFF).isEqualTo(i % 2 == 0 ? 0xFF : 0x7F);
        assertThat(out[at.script() + 0x24] & 0xFF).isEqualTo(at.pause());
        assertThat(AaaaPlus.diff(old, out)).containsKey(at.script() + 0x24);
        assertThat(AaaaPlus.firstWin(old, out)).as("a first win still runs `disappear`: its flag is the win")
                .doesNotContainKeys(at.script() + 0x24, at.script() + 0x25).containsEntry(dvs, 0xFA);
        assertThat(out[at.events() + 0x12] & 0xFF).isEqualTo(0xF0);
        int text = (out[at.script() + 6] & 0xFF | (out[at.script() + 7] & 0xFF) << 8) - 0x4000 + at.script() / 0x4000 * 0x4000;
        assertThat(Arrays.copyOfRange(out, text, text + AaaaPlus.SEEN.length)).isEqualTo(AaaaPlus.SEEN);
        byte[] plusTile = {0x00, 0x10, 0x10, 0x7C, 0x10, 0x10, 0x00, 0x00};
        assertThat(PokecenterDig.indexOf(out, plusTile, 0)).as("the font's + (Ö redrawn)").isGreaterThanOrEqualTo(0);
        byte[] name = Arrays.copyOfRange(PokecenterDig.text("AAAA"), 1, 5);
        byte[] plusName = {name[0], name[1], name[2], name[3], (byte) AaaaPlus.PLUS_CHAR, 0x50};
        assertThat(PokecenterDig.indexOf(out, plusName, 0)).as("AAAA+ in his record").isGreaterThanOrEqualTo(0);

        // The team: Lv 100, the moves the spec names, as this ROM spells them.
        PokemonGen2 game = PokecenterDig.game(original).orElseThrow().maps();
        Map<String, List<String>> moves = new LinkedHashMap<>();
        moves.put("ARTICUNO", List.of("ICE BEAM", "TOXIC", "REFLECT", "REST"));
        moves.put("DRAGONITE", List.of("THUNDER WAVE", "EARTHQUAKE", "THUNDERBOLT", "ICE BEAM"));
        moves.put("CHARIZARD", List.of("FIRE BLAST", "EARTHQUAKE", "ROCK SLIDE", "DRAGONBREATH"));
        moves.put("ZAPDOS", List.of("THUNDER", "DRILL PECK", "THUNDER WAVE", "REST"));
        moves.put("HYPNO", List.of("HYPNOSIS", "DREAM EATER", "PSYCHIC", "FIRE PUNCH"));
        moves.put("GOLEM", List.of("EARTHQUAKE", "ROCK SLIDE", "EXPLOSION", "CURSE"));
        int i = 0;
        for (var e : moves.entrySet()) {
            int at6 = 6 + i * 6;
            assertThat(V1Red.PLUS_RECORD[at6] & 0xFF).isEqualTo(100);
            assertThat(V1Red.PLUS_RECORD[at6 + 1] & 0xFF).as(e.getKey()).isEqualTo(game.speciesId(e.getKey()));
            for (int m = 0; m < 4; m++) {
                assertThat(V1Red.PLUS_RECORD[at6 + 2 + m] & 0xFF).as(e.getKey() + " " + e.getValue().get(m))
                        .isEqualTo(game.moveId(e.getValue().get(m)));
            }
            i++;
        }
        for (String species : AaaaPlus.REWARDS) {
            assertThat(AaaaPlus.spec(AaaaPlus.GIFT + (AaaaPlus.REWARDS.indexOf(species) + 1)).moves())
                    .as(species).allMatch(m -> game.moveId(m) != 0);
        }
    }

    /** One parked game per cartridge (the newest-looking: not from history). */
    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void thePlusIsDrawnAfterTheCreditsRedrewAe(Path rom) throws Exception {
        byte[] original = Files.readAllBytes(rom);
        assumeTrue(AaaaPlus.layout(original) != null, "not Gold, Silver or Crystal");
        byte[] out = AaaaPlus.patch(Credits.patch(original, "TOMÁS SIRIO")); // the boot chain's order
        byte[] umlautO = {0x28, 0x38, 0x44, (byte) 0x82, (byte) 0x82, 0x44, 0x38, 0x00};
        byte[] font = {0x10, 0x28, 0x28, 0x44, 0x7C, (byte) 0x82, (byte) 0x82, 0x00};
        int standard = PokecenterDig.indexOf(out, font, 0); // the first font copy: bank $3E's Font
        assertThat(Arrays.copyOfRange(out, standard + 0x41 * 8, standard + 0x42 * 8)).as("Ö is +").isNotEqualTo(umlautO)
                .containsExactly(0x00, 0x10, 0x10, 0x7C, 0x10, 0x10, 0x00, 0x00);
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void creditsAfterAWinAreInvertedAndNameOirisSamot(Path rom) throws Exception {
        byte[] original = Files.readAllBytes(rom);
        assumeTrue(AaaaPlus.layout(original) != null, "not Gold, Silver or Crystal");
        byte[] credited = Credits.patch(original, "TOMÁS SIRIO");
        byte[] out = AaaaPlus.credits(credited, "TOMÁS SIRIO");
        byte[] crystal = {0x1F, 0x7C, 0x3F, 0x03, (byte) 0xCB, 0x7D, (byte) 0xE7, 0x1C}; // RGB 31,00,31, 31,25,00, 11,14,31, 07,07,07
        byte[] gold = {(byte) 0xFF, 0x7F, 0x1D, 0x6D, 0x0F, 0x33, (byte) 0xE7, 0x1C}; // RGB 31,31,31, 29,08,27, 15,24,12, 07,07,07
        int pals = Math.max(PokecenterDig.indexOf(credited, crystal, 0), PokecenterDig.indexOf(credited, gold, 0));
        assertThat(pals).as("CreditsPalettes").isGreaterThanOrEqualTo(0);
        for (int i = 0; i < 8; i++) assertThat((out[pals + i] ^ credited[pals + i]) & 0xFF).isEqualTo(i % 2 == 0 ? 0xFF : 0x7F);
        assertThat(PokecenterDig.indexOf(out, Credits.encode(Credits.line("OIRIS SAMOT")), 0)).as("the new name").isGreaterThanOrEqualTo(0);
        assertThat(PokecenterDig.indexOf(out, Credits.encode(Credits.line("TOMÁS SIRIO")), 0)).as("the old one").isNegative();
        assertThat(AaaaPlus.diff(out, AaaaPlus.credits(credited, null))).as("without the credits flag: palettes only").isNotEmpty();
    }

    static Stream<Path> states() throws Exception {
        Map<String, Path> one = new LinkedHashMap<>();
        PokecenterDigTest.states().filter(p -> !p.toString().contains("/history/"))
                .forEach(p -> one.putIfAbsent(p.getFileName().toString(), p));
        return one.values().stream();
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("states")
    void redSpeaksWithRedEyesThenFieldsAShinyTeam(Path state) throws Exception {
        String cart = state.getFileName().toString().replace(".state", "");
        Path rom = DATA.resolve("roms").resolve(cart + ".gbc");
        byte[] original = Files.readAllBytes(rom);
        var game = PokecenterDig.game(original).orElse(null);
        assumeTrue(game != null, "not Gold, Silver or Crystal");
        boolean crystal = AaaaPlus.layout(original) == AaaaPlus.CRYSTAL;
        AaaaPlus.Layout at = AaaaPlus.layout(original);
        int tilemap = crystal ? 0xC4A0 : 0xC3A0, enemyDvs = crystal ? 0xD20C : 0xD0F5;
        int events = crystal ? 0xDA72 : 0xD7B7, redFlag = 1890;
        Path shots = Files.createTempDirectory("aaaa-plus-" + cart);

        V1Red red = new V1Red();
        EmulatorHost host = new EmulatorHost();
        host.insert("game", rom, Files.createTempDirectory("plus").resolve("game.sav"), r -> red.plus(red.patch(r)));
        AtomicReference<int[]> frame = new AtomicReference<>();
        host.onFrame(frame::set);
        host.afterFrame(AaaaPlus.hook(() -> true, AaaaPlus.gfx(original)));
        host.powerOn();
        try {
            host.loadState(Files.readAllBytes(state));
            assumeTrue(free(host, game), state.getParent().getFileName() + ": not free in the overworld");
            // As a player who beat AAAA and not the Elite Four since: the game keeps him hidden (Ezequiel, 2026-12-22).
            host.withBus(bus -> {
                bus.setByte(events + redFlag / 8, bus.getByte(events + redFlag / 8) | 1 << redFlag % 8);
                return PokecenterDig.teleport(game, bus, game.maps().map("SILVER_CAVE_ROOM_2"), 11, 6); // the way up
            });
            Thread.sleep(1500);
            assertThat(free(host, game)).as("in Room 2").isTrue();
            String why = host.withBus(bus -> {
                return PokecenterDig.teleport(game, bus, game.maps().map("SILVER_CAVE_ROOM_3"), 9, 11);
            });
            assertThat(why).isNull();
            for (int i = 0; i < 100 && !(free(host, game) && onRedsMap(host, at)); i++) Thread.sleep(50);
            png(frame.get(), shots.resolve("0-after-warp.png"));
            System.out.println("shots " + shots);
            byte[] where = host.readBytes(at.mapGroup(), 4);
            assertThat(onRedsMap(host, at)).as("in Silver Cave Room 3: " + Arrays.toString(game.maps().map("SILVER_CAVE_ROOM_3"))
                    + " now " + Arrays.toString(where) + " busy " + host.withBus(bus -> PokecenterDig.busy(game, bus))).isTrue();
            host.press(Button.UP, 2, 10); // face him (he blocks the step)
            Thread.sleep(300);
            png(frame.get(), shots.resolve("1-before.png"));
            assertThat(obPalette(host, AaaaPlus.SLOT, 2)).as("inverted").isNotEqualTo(AaaaPlus.RED_COLOUR);

            host.press(Button.A, 6, 10);
            byte[] want = Arrays.copyOfRange(PokecenterDig.text("The pibgrimage"), 1, 15);
            boolean said = false;
            for (int i = 0; i < 200 && !said; i++) {
                Thread.sleep(50);
                said = indexOf(host.readBytes(tilemap, 360), want) >= 0;
            }
            assertThat(said).as("The pibgrimage is not over...").isTrue();
            Thread.sleep(500);
            png(frame.get(), shots.resolve("2-speaking.png"));
            assertThat(obPalette(host, AaaaPlus.SLOT, 2)).as("red eyes' colour").isEqualTo(AaaaPlus.RED_COLOUR);
            assertThat(eyesRed(host, AaaaPlus.gfx(original))).as("his eye pixels in VRAM").isTrue();

            int battle = at.battleMode();
            for (int i = 0; i < 60 && host.withBus(bus -> bus.getByte(battle)) == 0; i++) host.press(Button.A, 6, 20);
            int[] dvs = new int[2];
            for (int i = 0; i < 60; i++) {
                host.press(Button.A, 6, 20);
                Thread.sleep(300);
                byte[] b = host.readBytes(enemyDvs - 6, 8); // species .. DVs
                if (b != null && (b[0] & 0xFF) == 144) {
                    dvs[0] = b[6] & 0xFF;
                    dvs[1] = b[7] & 0xFF;
                    break;
                }
            }
            Thread.sleep(1500);
            png(frame.get(), shots.resolve("3-battle.png"));
            assertThat(dvs).as("a shiny Articuno").containsExactly(0xFA, 0xAA);
            System.out.println("AAAA+ on " + state.getParent().getFileName() + "'s " + cart + ": screenshots in " + shots);
        } finally {
            host.shutdown();
        }
    }

    private static boolean onRedsMap(EmulatorHost host, AaaaPlus.Layout at) {
        byte[] b = host.readBytes(at.mapGroup(), 2);
        return b != null && b[0] == 3 && (b[1] & 0xFF) == at.map();
    }

    /** OBJ palette slot's colour from the hardware (OCPS/OCPD). */
    private static int obPalette(EmulatorHost host, int slot, int colour) {
        return host.withBus(bus -> {
            bus.setByte(0xFF6A, slot * 8 + colour * 2);
            int lo = bus.getByte(0xFF6B);
            bus.setByte(0xFF6A, slot * 8 + colour * 2 + 1);
            return lo | bus.getByte(0xFF6B) << 8;
        });
    }

    /** Somewhere in VRAM: his down-facing tile 0 with the eye pixel at colour 2. */
    private static boolean eyesRed(EmulatorHost host, byte[] gfx) {
        byte[] tile = Arrays.copyOf(gfx, 16);
        tile[14] &= (byte) ~(0x80 >> 6);
        return host.withBus(bus -> {
            int vbk = bus.getByte(0xFF4F) & 1;
            try {
                for (int bank = 0; bank < 2; bank++) {
                    bus.setByte(0xFF4F, bank);
                    outer:
                    for (int a = 0x8000; a < 0x9800; a += 16) {
                        for (int i = 0; i < 16; i++) if (bus.getByte(a + i) != (tile[i] & 0xFF)) continue outer;
                        return true;
                    }
                }
                return false;
            } finally {
                bus.setByte(0xFF4F, vbk);
            }
        });
    }

    private static boolean free(EmulatorHost host, PokecenterDig.Game game) throws Exception {
        for (int i = 0; i < 100; i++) {
            String why = host.withBus(bus -> PokecenterDig.busy(game, bus));
            if (why == null) return true;
            if (why.equals("nowhere yet")) return false;
            if (why.equals("busy") || why.equals("on the move")) Thread.sleep(20);
            else host.press(Button.B, 6, 30);
        }
        return false;
    }

    private static void png(int[] pixels, Path to) throws Exception {
        if (pixels == null) return;
        BufferedImage img = new BufferedImage(160, 144, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 160, 144, pixels, 0, 160);
        ImageIO.write(img, "png", to.toFile());
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        if (hay == null) return -1;
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return i;
        }
        return -1;
    }
}

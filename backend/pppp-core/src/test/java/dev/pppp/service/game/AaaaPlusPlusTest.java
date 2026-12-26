package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Bus;
import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import dev.pppp.model.TrainerScore;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class AaaaPlusPlusTest {
    private static final Path DATA = Path.of("../../data");

    @Test
    void rewardIsShinyPorygon2WithTriAttack() {
        GiftMon.Spec spec = AaaaPlusPlus.spec(AaaaPlusPlus.GIFT);
        assertThat(spec).isNotNull();
        assertThat(spec.species()).isEqualTo("Porygon2");
        assertThat(spec.shiny()).isTrue();
        assertThat(spec.egg()).isFalse();
        assertThat(spec.moves()).contains("Tri Attack");
        assertThat(AaaaPlusPlus.spec("aaaa-plus-1")).isNull();
        assertThat(AaaaPlusPlus.spec("mew")).isNull();
    }

    @Test
    void teamIsLevel121WithHeldItemsAndFitsInBankTail() {
        assertThat(V1Red.PLUS_PLUS_RECORD[5] & 0xFF).as("TRAINERTYPE_ITEM_MOVES").isEqualTo(3);
        assertThat(V1Red.PLUS_PLUS_RECORD.length).isLessThanOrEqualTo(0x40 - 3);
        for (int i = 0; i < 6; i++) {
            assertThat(V1Red.PLUS_PLUS_RECORD[6 + i * 7] & 0xFF).isEqualTo(121);
            assertThat(V1Red.PLUS_PLUS_RECORD[6 + i * 7 + 2] & 0xFF).isGreaterThan(0);
        }
    }

    @Test
    void seenTextFitsAndIsValidCharmap() {
        assertThat(AaaaPlusPlus.SEEN[0] & 0xFF).isEqualTo(0x00);
        assertThat(AaaaPlusPlus.SEEN[AaaaPlusPlus.SEEN.length - 1] & 0xFF).isEqualTo(0x57);
        // "0x79" in Gen 2 charmap: '0'=0xF6, 'x'=0xB7, '7'=0xFD, '9'=0xFF
        assertThat(Arrays.copyOfRange(AaaaPlusPlus.SEEN, 1, 5))
                .containsExactly((byte) 0xF6, (byte) 0xB7, (byte) 0xFD, (byte) 0xFF);
        assertThat(AaaaPlusPlus.SEEN.length).isLessThanOrEqualTo(0x40);
    }

    @Test
    void spriteGlitchesKeepRecognizableSilhouetteAndMutatePixels() {
        byte[] overworld = new byte[12 * 16];
        Arrays.fill(overworld, (byte) 0x3C);
        byte[] glitchedOw = AaaaPlusPlus.glitchOverworldTiles(overworld, 1, false);
        assertThat(glitchedOw).hasSize(overworld.length).isNotEqualTo(overworld);
        int unchangedOw = 0;
        for (int i = 0; i < overworld.length; i++) if (glitchedOw[i] == overworld[i]) unchangedOw++;
        assertThat(unchangedOw).as("most overworld bytes stay intact so Red is recognizable")
                .isGreaterThan(overworld.length / 2);

        byte[] frontpic = new byte[49 * 16];
        Arrays.fill(frontpic, (byte) 0x5A);
        assertThat(AaaaPlusPlus.glitchFrontpic(frontpic, 10)).hasSize(frontpic.length).isNotEqualTo(frontpic)
                .isEqualTo(AaaaPlusPlus.glitchFrontpic(frontpic, 10));
        assertThat(AaaaPlusPlus.glitchFrontpic(frontpic, AaaaPlusPlus.CYCLE - 1)).as("a clean moment").isEqualTo(frontpic);
        byte[] blank = new byte[49 * 16];
        for (int t = 0; t < AaaaPlusPlus.CYCLE; t++) {
            assertThat(AaaaPlusPlus.glitchFrontpic(blank, t)).as("nothing out of nothing").isEqualTo(blank);
        }
    }

    @Test
    void theHallOfFamePictureIsAStripOfTheSameEffect() throws Exception {
        int[] colours = {0xFFFFFFFF, 0xFF60B0F8, 0xFF405080, 0xFF000000};
        BufferedImage img = new BufferedImage(56, 56, BufferedImage.TYPE_INT_ARGB);
        for (int y = 8; y < 56; y++) for (int x = 12; x < 44; x++) img.setRGB(x, y, colours[(x / 3 + y / 5) % 4]);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        ImageIO.write(img, "png", raw);
        BufferedImage strip = ImageIO.read(new ByteArrayInputStream(AaaaPlusPlus.glitched(raw.toByteArray())));
        assertThat(strip.getWidth()).isEqualTo(56 * AaaaPlusPlus.STRIP_FRAMES);
        assertThat(strip.getHeight()).isEqualTo(56);
        int[] clean = img.getRGB(0, 0, 56, 56, null, 0, 56);
        int[] first = strip.getRGB(0, 0, 56, 56, null, 0, 56);
        int[] last = strip.getRGB(strip.getWidth() - 56, 0, 56, 56, null, 0, 56);
        assertThat(first).isNotEqualTo(clean);
        assertThat(last).as("a clean moment").isEqualTo(clean);
    }

    @Test
    void aGlitchedTrainerBreaksUpThenIsWholeInANewColour() {
        int[] clean = new int[16 * 16];
        for (int i = 0; i < clean.length; i++) if (i % 16 > 2 && i % 16 < 13) clean[i] = new int[] {0xFFF8D0A8, 0xFF38A048, 0xFF181818}[i / 16 % 3];
        int[] torn = Ghosts.glitchSprite(clean, 6), whole = Ghosts.glitchSprite(clean, 72);
        assertThat(Ghosts.glitchSprite(clean, 6)).isEqualTo(torn);
        int moved = 0;
        for (int i = 0; i < clean.length; i++) {
            if ((torn[i] == 0) != (clean[i] == 0)) moved++;
            assertThat(whole[i]).isEqualTo(clean[i] == 0xFF38A048 ? 0xFF00E1E1 : clean[i]);
        }
        assertThat(moved).isGreaterThan(4);
        int[] black = Arrays.stream(clean).map(c -> c == 0 ? 0 : 0xFF000000).toArray(); // a screen faded out
        assertThat(Ghosts.glitchSprite(black, 6)).isEqualTo(black);
    }

    @Test
    void creditsTitlesLoseTheirVowelsAsTheNameDoes() throws Exception {
        for (String cart : new String[] {"crystal-version-usa-europe-rev-1", "gold-version-usa-europe-sgb-enhanced-gb-compatible",
                "silver-version-usa-europe-sgb-enhanced-gb-compatible"}) {
            Path rom = DATA.resolve("roms").resolve("pokemon-" + cart + ".gbc");
            assumeTrue(Files.exists(rom), "needs data/roms");
            byte[] named = Credits.patch(Files.readAllBytes(rom), "TOMÁS SIRIO"), out = AaaaPlusPlus.credits(named, "TOMÁS SIRIO");
            assertThat(AaaaPlusTest.indexOf(named, Credits.encode("MAP DATA DESIGN@"))).isPositive();
            assertThat(AaaaPlusTest.indexOf(out, Credits.encode("MAP DATA DESIGN@"))).isNegative();
            assertThat(AaaaPlusTest.indexOf(out, Credits.encode("M?P D?T? D?S?GN@"))).isPositive();
        }
    }

    @Test
    void beatingAaaaPlusPlusGrantsEnoughTrainerScoreForSPlus() {
        var low = new TrainerScore(680, "Champion", "A", 200, 150, 90, 120, 60, 40, 20);
        var boostedLow = TrainerScoring.withAaaaPlusPlus(low);
        assertThat(boostedLow.score()).isGreaterThanOrEqualTo(920);
        assertThat(boostedLow.grade()).isEqualTo("S+");
        assertThat(boostedLow.title()).isEqualTo("Pokémon Master");
        assertThat(TrainerScoring.best(boostedLow, low).grade()).isEqualTo("S+");

        var high = new TrainerScore(860, "Mt. Silver Legend", "S", 200, 220, 130, 140, 80, 50, 40);
        var boostedHigh = TrainerScoring.withAaaaPlusPlus(high);
        assertThat(boostedHigh.score()).isEqualTo(960);
        assertThat(boostedHigh.grade()).isEqualTo("S+");
        var grown = new TrainerScore(950, "Pokémon Master", "S+", 200, 250, 150, 150, 100, 60, 40);
        assertThat(TrainerScoring.best(boostedHigh, grown).score()).as("never past the top").isEqualTo(1000);
    }

    static Stream<Path> roms() throws Exception {
        if (!Files.isDirectory(DATA.resolve("roms"))) return Stream.of();
        try (var files = Files.list(DATA.resolve("roms"))) {
            return files.filter(p -> p.toString().endsWith(".gbc")).sorted().toList().stream();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void patchesRedInRealRomWithMaxDvsLv121AndItems(Path rom) throws Exception {
        byte[] original = Files.readAllBytes(rom);
        AaaaPlus.Layout at = AaaaPlus.layout(original);
        assumeTrue(at != null, "not Gold, Silver or Crystal");
        V1Red red = new V1Red();
        byte[] old = red.patch(original);
        byte[] out = red.plusPlus(old);
        assertThat(out).isNotSameAs(old);
        int dvs = at.dvs() + (0x3F - 1) * 2;
        assertThat(new int[] {out[dvs] & 0xFF, out[dvs + 1] & 0xFF}).containsExactly(0xFF, 0xFF);
        for (int c = 1; c < 0x43; c++) if (c != 0x3F) { // so perfect DVs are only ever his
            assertThat(original[at.dvs() + (c - 1) * 2] & original[at.dvs() + (c - 1) * 2 + 1] & 0xFF).isNotEqualTo(0xFF);
        }
        assertThat(out[at.script() + 0x24] & 0xFF).isEqualTo(at.pause());
        assertThat(out[at.events() + 0x12] & 0xFF).isEqualTo(0xF0);
        int text = (out[at.script() + 6] & 0xFF | (out[at.script() + 7] & 0xFF) << 8) - 0x4000 + at.script() / 0x4000 * 0x4000;
        assertThat(Arrays.copyOfRange(out, text, text + AaaaPlusPlus.SEEN.length)).isEqualTo(AaaaPlusPlus.SEEN);

        PokemonGen2 game = PokecenterDig.game(original).orElseThrow().maps();
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("ARTICUNO", List.of("LEFTOVERS", "ICE BEAM", "REST", "SLEEP TALK", "WHIRLWIND"));
        expected.put("DRAGONITE", List.of("MIRACLEBERRY", "THUNDER WAVE", "EARTHQUAKE", "ICE BEAM", "HAZE"));
        expected.put("CHARIZARD", List.of("CHARCOAL", "FIRE BLAST", "EARTHQUAKE", "ROCK SLIDE", "BELLY DRUM"));
        expected.put("ZAPDOS", List.of("LEFTOVERS", "THUNDERBOLT", "DRILL PECK", "REST", "SLEEP TALK"));
        expected.put("HYPNO", List.of("LEFTOVERS", "PSYCHIC", "THUNDER WAVE", "REFLECT", "REST"));
        expected.put("GOLEM", List.of("QUICK CLAW", "EARTHQUAKE", "ROCK SLIDE", "CURSE", "EXPLOSION"));
        int i = 0;
        for (var e : expected.entrySet()) {
            int at7 = 6 + i * 7;
            assertThat(V1Red.PLUS_PLUS_RECORD[at7] & 0xFF).isEqualTo(121);
            assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 1] & 0xFF).as(e.getKey()).isEqualTo(game.speciesId(e.getKey()));
            assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 2] & 0xFF).as(e.getKey() + " item").isEqualTo(game.itemId(e.getValue().get(0)));
            for (int m = 0; m < 4; m++) {
                assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 3 + m] & 0xFF).as(e.getKey() + " " + e.getValue().get(m + 1))
                        .isEqualTo(game.moveId(e.getValue().get(m + 1)));
            }
            i++;
        }
        GiftMon.Spec reward = AaaaPlusPlus.spec(AaaaPlusPlus.GIFT);
        assertThat(game.speciesId(reward.species())).isEqualTo(AaaaPlusPlus.REWARD_DEX);
        assertThat(reward.moves()).allMatch(m -> game.moveId(m) != 0);
    }

    /** Per cartridge, its parked games (not from history). */
    static Stream<List<Path>> states() throws Exception {
        Map<String, List<Path>> by = new LinkedHashMap<>();
        PokecenterDigTest.states().filter(p -> !p.toString().contains("/history/"))
                .forEach(p -> by.computeIfAbsent(p.getFileName().toString(), k -> new ArrayList<>()).add(p));
        return by.values().stream();
    }

    /**
     * The real battle, on a parked game per cartridge: the hook must glitch the enemy's picture where the game draws
     * it (vTiles2, $9000) and nothing else, stay out of the menus, and the credits after the win must shake but not the
     * overworld after them. Screenshots go to a temp folder.
     */
    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("states")
    void glitchesTheRealBattleAndCredits(List<Path> states) throws Exception {
        String cart = states.get(0).getFileName().toString().replace(".state", "");
        Path rom = DATA.resolve("roms").resolve(cart + ".gbc");
        byte[] original = Files.readAllBytes(rom);
        var game = PokecenterDig.game(original).orElse(null);
        assumeTrue(game != null, "not Gold, Silver or Crystal");
        AaaaPlus.Layout at = AaaaPlus.layout(original);
        boolean crystal = at == AaaaPlus.CRYSTAL;
        int tilemap = crystal ? 0xC4A0 : 0xC3A0;
        int enemy = crystal ? 0xD206 : 0xD0EF, party = crystal ? 0xD288 : 0xDD5D;
        Path shots = Files.createTempDirectory("aaaa-pp-" + cart);
        System.out.println("shots " + shots);

        V1Red red = new V1Red();
        EmulatorHost host = new EmulatorHost();
        host.insert("game", rom, Files.createTempDirectory("pp").resolve("game.sav"),
                r -> AaaaPlusPlus.credits(red.plusPlus(red.patch(Credits.patch(r, "TOMÁS SIRIO"))), "TOMÁS SIRIO"));
        AtomicReference<int[]> frame = new AtomicReference<>();
        host.onFrame(frame::set);
        AtomicBoolean on = new AtomicBoolean(), won = new AtomicBoolean(), weak = new AtomicBoolean();
        host.afterFrame(AaaaPlusPlus.hook(on::get, AaaaPlus.gfx(original), () -> {}));
        host.afterFrame(AaaaCalls.battles(o -> won.set("beaten".equals(o))));
        host.afterFrame(AaaaPlusPlus.creditsGlitch(won::get));
        host.afterFrame(bus -> { // his team at 1 HP, so the parked party wins
            if (!weak.get() || bus.wramBank() != 1 || bus.getByte(at.battleMode()) == 0) return;
            for (int i = 0; i < 6; i++) {
                bus.setByte(party + i * 48 + 0x22, 0);
                bus.setByte(party + i * 48 + 0x23, 0);
            }
            if (bus.getByte(enemy + 16) != 0 || bus.getByte(enemy + 17) > 1) {
                bus.setByte(enemy + 16, 0);
                bus.setByte(enemy + 17, 1);
            }
        });
        host.powerOn();
        try {
            host.setSpeed(4);
            boolean free = false;
            for (int i = 0; i < states.size() && !free; i++) {
                host.loadState(Files.readAllBytes(states.get(i)));
                free = AaaaPlusTest.free(host, game) && fighters(host, crystal);
                if (free) System.out.println(cart + ": " + states.get(i).getParent().getFileName());
            }
            assumeTrue(free, "nobody free in the overworld with a party");
            host.withBus(bus -> PokecenterDig.teleport(game, bus, game.maps().map("SILVER_CAVE_ROOM_2"), 11, 6));
            Thread.sleep(500);
            assumeTrue(AaaaPlusTest.free(host, game));
            host.withBus(bus -> {
                int flag = (crystal ? 0xDA72 : 0xD7B7) + 1890 / 8; // EVENT_RED_IN_MT_SILVER hides him
                bus.setByte(flag, bus.getByte(flag) & ~(1 << 1890 % 8));
                return PokecenterDig.teleport(game, bus, game.maps().map("SILVER_CAVE_ROOM_3"), 9, 11);
            });
            for (int i = 0; i < 100 && !(AaaaPlusTest.free(host, game) && AaaaPlusTest.onRedsMap(host, at)); i++) Thread.sleep(20);
            assertThat(AaaaPlusTest.onRedsMap(host, at)).isTrue();
            host.press(Button.UP, 2, 10);
            Thread.sleep(150);
            byte[] summit = host.saveState();
            byte[] clean = null;
            for (boolean glitch : new boolean[] {false, true}) { // first as the game draws it, then with the hook
                host.loadState(summit);
                on.set(glitch);
                Thread.sleep(150);
                AaaaPlusTest.png(frame.get(), shots.resolve("1-summit.png"));

                host.press(Button.A, 6, 10);
                Thread.sleep(800);
                AaaaPlusTest.png(frame.get(), shots.resolve("2-speaking.png"));
                for (int i = 0; i < 60 && host.withBus(bus -> bus.getByte(at.battleMode())) == 0; i++) host.press(Button.A, 6, 20);
                int menu = tilemap + 14 * 20; // the battle menu's FIGHT
                byte[] fight = Arrays.copyOfRange(PokecenterDig.text("FIGHT"), 1, 6);
                boolean ready = false;
                for (int i = 0; i < 120 && !ready; i++) {
                    Thread.sleep(100);
                    AaaaPlusTest.png(frame.get(), shots.resolve("3-intro-" + (100 + i) + ".png"));
                    ready = AaaaPlusTest.indexOf(host.readBytes(menu, 80), fight) >= 0;
                    if (!ready && i % 3 == 2) host.press(Button.A, 6, 4);
                }
                assertThat(ready).as("the battle menu").isTrue();
                AaaaPlusTest.png(frame.get(), shots.resolve("4-articuno.png"));
                if (!glitch) clean = host.withBus(bus -> tiles(bus, 0x9000));
            }
            int level = host.withBus(bus -> bus.getByte(enemy + 13));
            assertThat(level).as("Lv").isEqualTo(121);
            int dvs = host.withBus(bus -> bus.getByte(enemy + 6) << 8 | bus.getByte(enemy + 7));
            assertThat(dvs).as("perfect").isEqualTo(0xFFFF);
            Set<Integer> objects = new HashSet<>(), pictures = new HashSet<>(), colours = new HashSet<>();
            for (int i = 0; i < 80; i++) { // two cycles and more
                objects.add(host.withBus(bus -> Arrays.hashCode(tiles(bus, 0x8000))));
                pictures.add(host.withBus(bus -> Arrays.hashCode(tiles(bus, 0x9000))));
                colours.add(host.withBus(AaaaPlusPlusTest::enemyColour));
                AaaaPlusTest.png(frame.get(), shots.resolve("4-glitch-" + (100 + i) + ".png"));
                Thread.sleep(15);
            }
            // What it draws is the picture the game loaded, glitched once: never a glitch of a glitch.
            Set<Integer> want = new HashSet<>();
            for (int t = 0; t < 40_000; t++) want.add(Arrays.hashCode(AaaaPlusPlus.glitchFrontpic(clean, t)));

            won.set(false); // the first pass, cut short by loadState, looked like a win
            weak.set(true);
            for (int i = 0; i < 400 && !won.get(); i++) {
                host.press(Button.A, 6, 4);
                Thread.sleep(60);
                if (i % 5 == 0) AaaaPlusTest.png(frame.get(), shots.resolve("5-battle-" + (100 + i) + ".png"));
            }
            assertThat(won.get()).as("won").isTrue();
            int vblank = crystal ? 0xFF9E : 0xFFA0, line = (crystal ? 0xD100 : 0xC700) + 0x40;
            Set<Integer> walkers = ConcurrentHashMap.newKeySet(); // the Pokémon along the top
            Set<Integer> scrolls = ConcurrentHashMap.newKeySet(); // of a text line, once the credits run
            host.afterFrame(bus -> {
                if (bus.getByte(vblank) != 5 || crystal && bus.wramBank() != 5) return;
                scrolls.add(bus.getByte(line));
                walkers.add(Arrays.hashCode(tiles(bus, 0x9000, 16)));
            });
            for (int i = 0; i < 300 && scrolls.isEmpty(); i++) {
                host.press(Button.A, 6, 4);
                Thread.sleep(40);
            }
            for (int i = 0; i < 24; i++) {
                Thread.sleep(170);
                AaaaPlusTest.png(frame.get(), shots.resolve("6-credits-" + (100 + i) + ".png"));
            }
            assertThat(scrolls).as("the credits' text twitches").containsExactlyInAnyOrder(0, 3, 0xFD);
            assertThat(walkers.size()).as("the Pokémon collapses: more than its 4 pictures, whole or half loaded").isGreaterThan(12);
            assertThat(pictures.size()).as("the enemy picture crawls").isGreaterThan(2);
            int shiny = 2 * 0x4000 + (crystal ? 0x68CE : 0x6D3D) - 0x4000 + 144 * 8 + 4; // PokemonPalettes: 2 normal, 2 shiny colours
            assertThat(colours).as("Articuno's shiny colour and the flash's").containsExactlyInAnyOrder(
                    original[shiny] & 0xFF | (original[shiny + 1] & 0xFF) << 8, 31 | 4 << 5 | 20 << 10);
            assertThat(objects.size()).as("the object tiles are left alone").isEqualTo(1);
            assertThat(want).containsAll(pictures);
        } finally {
            host.shutdown();
        }
    }

    private static boolean fighters(EmulatorHost host, boolean crystal) {
        byte[] count = host.readBytes(crystal ? 0xDCD7 : 0xDA22, 1); // wPartyCount
        return count != null && count[0] > 0 && count[0] <= 6;
    }

    /** The enemy picture's first middle colour, from the hardware. */
    private static int enemyColour(Bus bus) {
        bus.setByte(0xFF68, 10);
        int lo = bus.getByte(0xFF69);
        bus.setByte(0xFF68, 11);
        return lo | bus.getByte(0xFF69) << 8;
    }

    private static byte[] tiles(Bus bus, int from) {
        return tiles(bus, from, 49);
    }

    private static byte[] tiles(Bus bus, int from, int count) {
        int vbk = bus.getByte(0xFF4F) & 1;
        bus.setByte(0xFF4F, 0);
        byte[] b = new byte[count * 16];
        for (int i = 0; i < b.length; i++) b[i] = (byte) bus.getByte(from + i);
        bus.setByte(0xFF4F, vbk);
        return b;
    }
}

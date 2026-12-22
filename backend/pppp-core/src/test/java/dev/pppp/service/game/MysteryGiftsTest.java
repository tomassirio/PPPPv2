package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Bus;
import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

class MysteryGiftsTest {
    /** 64 KiB of memory; the PC list at 0xD000. */
    static final class Mem implements Bus {
        final int[] b = new int[0x10000];
        public int getByte(int a) { return b[a]; }
        public void setByte(int a, int v) { b[a] = v & 0xFF; }
    }

    @Test
    void stacksOrAppendsAndRespectsTheLimits() {
        Mem m = new Mem();
        int pc = 0xD000;
        m.b[pc] = 1; m.b[pc + 1] = 0x20; m.b[pc + 2] = 98; m.b[pc + 3] = 0xFF; // one Potion stack of 98
        assertThat(MysteryGifts.put(m, pc, 0x20, 1)).isTrue();
        assertThat(m.b[pc + 2]).isEqualTo(99);
        assertThat(MysteryGifts.put(m, pc, 0x20, 1)).isTrue(); // the stack is full: a new entry
        assertThat(m.b[pc]).isEqualTo(2);
        assertThat(new int[] {m.b[pc + 3], m.b[pc + 4], m.b[pc + 5]}).containsExactly(0x20, 1, 0xFF);
        m.b[pc + 5] = 0x00; // not a list (no -1 after the last entry): nothing written
        assertThat(MysteryGifts.put(m, pc, 0x30, 1)).isFalse();
        assertThat(m.b[pc]).isEqualTo(2);
    }

    static Stream<Path> roms() throws Exception {
        Path dir = Path.of("../../data/roms");
        return Files.isDirectory(dir) ? Files.list(dir).filter(p -> p.toString().endsWith(".gbc")) : Stream.empty();
    }

    @ParameterizedTest(allowZeroInvocations = true) // no ROMs in data/ (CI): nothing to run
    @MethodSource("roms")
    void everyGiftExistsInEveryGame(Path rom) throws Exception {
        PokemonGen2 game = PokemonGen2.forRom(Files.readAllBytes(rom));
        assumeTrue(game != null, "not Gold, Silver or Crystal");
        for (var g : MysteryGifts.CATALOG) {
            if (!g.pokemon()) {
                assertThat(game.itemId(g.name())).as(g.name() + " in " + rom.getFileName()).isPositive();
                continue;
            }
            for (int seed = 0; seed < 50; seed++) { // the Odd Egg's every baby
                var spec = MysteryGifts.EVENTS.get(g.id()).apply(new java.util.Random(seed));
                assertThat(game.speciesId(spec.species())).as(spec.species()).isPositive();
                for (String move : spec.moves()) assertThat(game.moveId(move)).as(move + " in " + rom.getFileName()).isPositive();
            }
        }
    }

    @Test
    void growthRatesAndOddEggOdds() {
        assertThat(GiftMon.exp(0, 30)).isEqualTo(27000); // medium fast: n^3
        assertThat(GiftMon.exp(5, 30)).isEqualTo(33750); // slow: 5n^3/4
        assertThat(GiftMon.exp(3, 5)).isEqualTo(135); // medium slow
        var r = new java.util.Random(1);
        for (int i = 0; i < 1000; i++) assertThat(GiftMon.oddEgg(r).moves()).contains("Dizzy Punch");
    }

    static Stream<Path> states() throws Exception {
        return PokecenterDigTest.states();
    }

    @ParameterizedTest(allowZeroInvocations = true) // no parked states in data/ (CI): nothing to run
    @MethodSource("states")
    void eventPokemonJoinTheParty(Path state) throws Exception {
        String cart = state.getFileName().toString().replace(".state", "");
        Path rom = Path.of("../../data/roms").resolve(cart + ".gbc");
        byte[] bytes = Files.readAllBytes(rom);
        PokemonGen2 game = PokemonGen2.forRom(bytes);
        var dig = PokecenterDig.game(bytes);
        assumeTrue(game != null && dig.isPresent(), "not Gold, Silver or Crystal");
        Path sav = Files.createTempDirectory("gift").resolve("game.sav");
        if (Files.exists(state.resolveSibling(cart + ".sav"))) Files.copy(state.resolveSibling(cart + ".sav"), sav);
        var host = new dev.pppp.emulator.EmulatorHost();
        host.insert("game", rom, sav);
        host.powerOn();
        try {
            host.loadState(Files.readAllBytes(state));
            host.press(dev.pppp.emulator.Button.WAIT, 10, 0);
            int p = game.partyCount();
            int before = host.withBus(bus -> bus.getByte(p));
            assumeTrue(before >= 1 && before <= 4, state.getParent().getFileName() + ": no room for two in the party");
            assertThat(host.<Boolean>withBus(bus -> GiftMon.partyFull(bus, game))).isFalse();
            String why = "busy";
            for (int i = 0; i < 100 && why != null; i++) {
                why = host.withBus(bus -> PokecenterDig.busy(dig.get(), bus));
                if (why != null) Thread.sleep(20);
            }
            assumeTrue(why == null, why);
            var celebi = MysteryGifts.EVENTS.get("celebi").apply(new java.util.Random(1));
            var egg = MysteryGifts.EVENTS.get("odd-egg").apply(new java.util.Random(1));
            assertThat(host.<Boolean>withBus(bus -> GiftMon.add(bus, game, celebi, new java.util.Random(1)))).isTrue();
            assertThat(host.<Boolean>withBus(bus -> GiftMon.add(bus, game, egg, new java.util.Random(1)))).isTrue();
            int[] got = host.withBus(bus -> {
                int mon = p + 1 + 6 + 1 + before * 48;
                return new int[] {bus.getByte(p), bus.getByte(p + 1 + before), bus.getByte(mon + 31), bus.getByte(mon + 2),
                        bus.getByte(p + 2 + before), bus.getByte(p + 3 + before)};
            });
            assertThat(got[0]).as("party count").isEqualTo(before + 2);
            assertThat(got[1]).as("species list").isEqualTo(game.speciesId("Celebi"));
            assertThat(got[2]).as("level").isEqualTo(30);
            assertThat(got[3]).as("first move").isEqualTo(game.moveId("Heal Bell"));
            assertThat(got[4]).as("the egg in the species list").isEqualTo(0xFD);
            assertThat(got[5]).as("list end").isEqualTo(0xFF);
            // Filled up to six: the next one waits (MysteryGifts.deliver tells them and moves on to other gifts).
            while (host.<Integer>withBus(bus -> bus.getByte(p)) < 6)
                assertThat(host.<Boolean>withBus(bus -> GiftMon.add(bus, game, celebi, new java.util.Random(1)))).isTrue();
            assertThat(host.<Boolean>withBus(bus -> GiftMon.partyFull(bus, game))).isTrue();
            assertThat(host.<Boolean>withBus(bus -> GiftMon.add(bus, game, egg, new java.util.Random(1)))).isFalse();
            host.press(dev.pppp.emulator.Button.WAIT, 60, 0); // the game keeps running with them
            System.out.println("Celebi and an Odd Egg (" + egg.species() + (egg.shiny() ? ", shiny" : "") + ") joined "
                    + state.getParent().getFileName() + "'s " + cart + " party (" + before + " -> " + got[0] + ")");
        } finally {
            host.shutdown();
        }
    }

    /** One battery save per cartridge that has been saved in the game. */
    static Stream<Path> saves() throws Exception {
        Path dir = Path.of("../../data/saves");
        if (!Files.isDirectory(dir)) return Stream.empty();
        Map<String, Path> byCart = new TreeMap<>();
        try (Stream<Path> files = Files.walk(dir, 2)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".sav")).sorted().toList()) {
                byte[] sav = Files.readAllBytes(p);
                Path rom = Path.of("../../data/roms").resolve(p.getFileName().toString().replace(".sav", ".gbc"));
                if (sav.length > 0x2008 && sav[0x2008] == 99 && Files.exists(rom)) byCart.putIfAbsent(p.getFileName().toString(), p);
            }
        }
        return byCart.values().stream();
    }

    /** With six in the party a gift goes to a box, and a Reset right after (nothing saved) keeps it, once. */
    @ParameterizedTest(allowZeroInvocations = true) // no saves in data/ (CI): nothing to run
    @MethodSource("saves")
    void aFullPartySendsItToABoxAndResetKeepsIt(Path original) throws Exception {
        String cart = original.getFileName().toString().replace(".sav", "");
        Path rom = Path.of("../../data/roms").resolve(cart + ".gbc");
        var found = PokecenterDig.game(Files.readAllBytes(rom));
        assumeTrue(found.isPresent(), "not Gold, Silver or Crystal");
        PokecenterDig.Game dig = found.get();
        PokemonGen2 game = dig.maps();
        Path sav = Files.createTempDirectory("giftbox").resolve("game.sav");
        Files.copy(original, sav);
        EmulatorHost host = new EmulatorHost();
        host.insert("game", rom, sav);
        host.powerOn();
        try {
            assertThat(continued(host, dig)).as("in the game").isTrue();
            GiftMon.Spec bulbasaur = AaaaPlus.spec("aaaa-plus-1");
            int current = host.withBus(game::currentBox);
            int[] before = host.withBus(bus -> counts(bus, game));
            assumeTrue(before[0] < 20, "box 1 is full");
            int fits = 20 - before[0]; // box 1 to the brim, then one more for box 2
            for (int i = 0; i < fits; i++) {
                assertThat(host.<Integer>withBus(bus -> GiftMon.box(bus, game, bulbasaur, new Random(1)))).isEqualTo(1);
            }
            assertThat(host.<Integer>withBus(bus -> GiftMon.box(bus, game, bulbasaur, new Random(1)))).as("the next box").isGreaterThan(1);
            int[] boxed = host.withBus(bus -> counts(bus, game));
            assertThat(boxed[0]).isEqualTo(20);

            host.reset();
            assertThat(continued(host, dig)).as("back in the game").isTrue();
            assertThat(host.<int[]>withBus(bus -> counts(bus, game))).as("every box after Reset").containsExactly(boxed);
            int species = game.speciesId("Bulbasaur");
            int[] mon = host.withBus(bus -> {
                bus.setByte(0x0000, 0x0A);
                try {
                    bus.setByte(0x4000, current == 0 ? 1 : 2);
                    int box = current == 0 ? game.activeBox() : 0xA000, dex = game.dexCaught() + (species - 1) / 8;
                    return new int[] {bus.getByte(box + 20), bus.getByte(box + 21), bus.getByte(box + 22 + 19 * 32),
                            bus.getByte(box + 22 + 19 * 32 + 31), bus.getByte(dex) >> (species - 1) % 8 & 1};
                } finally {
                    bus.setByte(0x0000, 0x00);
                }
            });
            assertThat(mon).as("species list, its end, struct, level, caught").containsExactly(species, 0xFF, species, 10, 1);
            System.out.println(cart + ": " + fits + " gifts in box 1, one in the next, kept by a Reset");
        } finally {
            host.shutdown();
        }
    }

    /** How many each box holds: the box in use from sBox. */
    private static int[] counts(Bus bus, PokemonGen2 game) {
        int[] counts = new int[14];
        int current = game.currentBox(bus);
        bus.setByte(0x0000, 0x0A);
        try {
            for (int n = 0; n < 14; n++) {
                bus.setByte(0x4000, n == current ? 1 : 2 + n / 7);
                counts[n] = bus.getByte(n == current ? game.activeBox() : 0xA000 + n % 7 * 0x450);
            }
        } finally {
            bus.setByte(0x0000, 0x00);
        }
        return counts;
    }

    /** Boots, then presses through the title screen and Continue until the player is free, and still is a second later. */
    private static boolean continued(EmulatorHost host, PokecenterDig.Game dig) throws Exception {
        Thread.sleep(3000);
        for (int i = 0; i < 60; i++) {
            if (host.withBus(bus -> PokecenterDig.busy(dig, bus)) == null) {
                Thread.sleep(1000);
                if (host.withBus(bus -> PokecenterDig.busy(dig, bus)) == null) return true;
            }
            host.press(i % 4 == 0 ? Button.START : i % 4 == 2 ? Button.B : Button.A, 6, 40);
            Thread.sleep(250);
        }
        return false;
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void noteWordsAreEveryItemAndMove(Path rom) throws Exception {
        PokemonGen2 game = PokemonGen2.forRom(Files.readAllBytes(rom));
        assumeTrue(game != null, "not Gold, Silver or Crystal");
        System.out.println(rom.getFileName() + ": " + game.itemWords().size() + " items, " + game.moveWords().size() + " moves");
        assertThat(game.itemWords()).contains("Master Ball", "Rare Candy", "Bicycle", "Leftovers").doesNotContain("Tm01", "Teru-Sama");
        assertThat(game.moveWords()).hasSize(251).contains("Surf", "Dizzy Punch");
    }
}

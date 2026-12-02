package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The network cable (sameboy_jni.c "Network cable"): two real parked games, each on its own emulator thread at 1x as on
 * two workers, the messages carried by a scheduler with a one-way delay as the brain would. A whole trade and a link
 * battle, Crystal with Crystal, with Silver, and Gold with Silver. Needs data/'s ROMs and saves (skipped without).
 */
class NetworkCableTest {
    private static final Path DATA = Path.of("../../data");
    private static final String CRYSTAL = "pokemon-crystal-version-usa-europe-rev-1";
    /** pret symbols (pokecrystal11.sym; pokegold.sym and pokesilver.sym agree on WRAM): parties, battle state. */
    private record Addr(int otCount, int partyCount, int mon, int monHp, int enemy, int enemyHp, int mode, int result) {}
    private static final Addr CRYSTAL_AT = new Addr(0xD280, 0xDCD7, 0xC62C, 0xC63C, 0xD206, 0xD216, 0xD22D, 0xD0EE);
    private static final Addr GS_AT = new Addr(0xDD55, 0xDA22, 0xCB0C, 0xCB1C, 0xD0EF, 0xD0FF, 0xD116, 0xCFE9);
    private static final String SILVER = "pokemon-silver-version-usa-europe-sgb-enhanced-gb-compatible",
            GOLD = "pokemon-gold-version-usa-europe-sgb-enhanced-gb-compatible";

    private record Player(String name, EmulatorHost host, PokecenterDig.Game game, Addr at) {
        String map() {
            int g = game.at().mapGroup();
            int[] m = host.withBus(bus -> new int[] {bus.getByte(g), bus.getByte(g + 1)});
            return game.maps().mapId(m[0], m[1]);
        }

        int[] xy() {
            int g = game.at().mapGroup();
            return host.withBus(bus -> new int[] {bus.getByte(g + 3), bus.getByte(g + 2)});
        }

        /** Count and up to 6 species, or null while another WRAM bank is in. */
        int[] party(int at) {
            byte[] b = host.readBytes(at, 7);
            if (b == null) return null;
            int[] out = new int[7];
            for (int i = 0; i < 7; i++) out[i] = b[i] & 0xFF;
            return Arrays.copyOf(out, 1 + Math.min(6, out[0]));
        }
    }

    /** n frames of wall time. */
    private static void frames(int n) throws InterruptedException {
        Thread.sleep(n * 1000L / 60);
    }

    /** spec: user[:cartridge[:the cartridge whose .sav to play, booted through the title screen]]. */
    private static Player boot(String name, String spec, String kind) throws Exception {
        String[] s = spec.split(":");
        String user = s[0], cart = s.length > 1 ? s[1] : CRYSTAL, savCart = s.length > 2 ? s[2] : null;
        Path rom = DATA.resolve("roms/" + cart + ".gbc"), saves = DATA.resolve("saves/" + user);
        Path from = savCart == null ? saves.resolve(cart + ".sav") : saves.resolve(savCart + ".sav");
        assumeTrue(Files.exists(rom) && Files.exists(savCart != null ? from : saves.resolve(cart + ".state")), "no save for " + spec);
        Path sav = Files.createTempDirectory("network-cable").resolve("game.sav");
        Files.copy(from, sav);
        EmulatorHost host = new EmulatorHost();
        host.insert(cart, rom, sav, PokecenterDig::patch);
        host.afterFrame(PokecenterDig.patientReceptionist(host::isLinked));
        host.powerOn();
        frames(90); // the boot ROM
        var game = PokecenterDig.game(Files.readAllBytes(rom)).orElseThrow();
        Player p = new Player(name, host, game, cart.equals(CRYSTAL) ? CRYSTAL_AT : GS_AT);
        if (savCart == null) {
            host.loadState(Files.readAllBytes(saves.resolve(cart + ".state")));
        } else { // the intro, the title (START), CONTINUE (A), its summary (A), then into the game
            frames(60 * 12);
            for (Button b : new Button[] {Button.START, Button.A, Button.A}) {
                tap(p, b);
                frames(90);
            }
            for (int i = 0; i < 40 && host.<String>withBus(bus -> PokecenterDig.check(game, bus)) != null; i++) {
                tap(p, Button.A);
                frames(30);
            }
            frames(240);
        }
        // An early save: the Cable Club opened (as the admin's Open does), Cherrygrove's Center as the last one visited.
        host.withBus(bus -> {
            int flag = Gen2Save.EVENT_GAVE_MYSTERY_EGG_TO_ELM, address = game.maps().eventFlagAddress(flag);
            bus.setByte(address, bus.getByte(address) | 1 << flag % 8);
            if ("there is no Pokémon Center to go to yet".equals(PokecenterDig.check(game, bus))) {
                int[] town = game.maps().map("CHERRYGROVE_CITY");
                bus.setByte(game.at().lastSpawn(), town[0]);
                bus.setByte(game.at().lastSpawn() + 1, town[1]);
            }
            // The game never trades away the last fighter: a lone Pokémon gets company (as a Mystery Gift would).
            Random random = new Random(name.hashCode()); // a's and b's gifts differ (DVs)
            if (bus.getByte(p.at().partyCount()) == 1)
                GiftMon.add(bus, game.maps(), new GiftMon.Spec("Pidgey", 5, List.of("Tackle"), false, false), random);
            if (savCart != null) { // another console's save: not the same first Pokémon as theirs
                GiftMon.remove(bus, game.maps(), 0);
                GiftMon.add(bus, game.maps(), new GiftMon.Spec("Sentret", 5, List.of("Tackle"), false, false), random);
            }
            return null;
        });
        String why = host.withBus(bus -> PokecenterDig.check(game, bus));
        for (int i = 0; i < 60 && why != null && (why.startsWith("in a menu") || why.equals("busy") || why.equals("on the move")); i++) {
            if (why.startsWith("in a menu")) tap(p, Button.B);
            frames(2);
            why = host.withBus(bus -> PokecenterDig.check(game, bus));
        }
        assumeTrue(why == null, why);
        assertThat(host.<Boolean>withBus(bus -> PokecenterDig.queue(user, game, bus, kind))).isTrue();
        return p;
    }

    private static void tap(Player p, Button b) throws InterruptedException {
        tap(p, b, null, null);
    }

    /** Each its own button (null: none): held 6 frames, released 24. */
    private static void tap(Player a, Button ba, Player b, Button bb) throws InterruptedException {
        if (ba != null) a.host.hold(ba, true);
        if (bb != null) b.host.hold(bb, true);
        frames(6);
        if (ba != null) a.host.hold(ba, false);
        if (bb != null) b.host.hold(bb, false);
        frames(24);
    }

    /** The next step toward (x, y) on row 5 then up, or null once there. */
    private static Button toward(Player p, int x, int y) {
        int[] at = p.xy();
        if (at[0] == x && at[1] == y) return null;
        return at[1] > 5 ? Button.UP : at[0] < x ? Button.RIGHT : at[0] > x ? Button.LEFT : Button.UP;
    }

    /** A cable between a and b with this one-way delay (ms), as two workers and the brain would carry it. */
    private static ScheduledExecutorService wire(EmulatorHost a, EmulatorHost b, long delayMs) {
        ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor(); // one thread: order kept
        a.plugNetwork(m -> net.schedule(() -> b.cableReceive(m), delayMs, TimeUnit.MILLISECONDS), () -> {});
        b.plugNetwork(m -> net.schedule(() -> a.cableReceive(m), delayMs, TimeUnit.MILLISECONDS), () -> {});
        return net;
    }

    private static String users(String pair) {
        return switch (pair) {
            case "CxC" -> "pib.cami@example.com,linktest@local";
            case "CxS" -> "pib.cami@example.com,spectator@test.dev.:" + SILVER;
            case "GxS" -> "linktest-gold@local:" + GOLD + ":" + GOLD + ",spectator@test.dev.:" + SILVER;
            default -> throw new IllegalArgumentException(pair);
        };
    }

    /** Plugged, walked into the room, seated, talked to the console, and the parties crossed the cable. */
    private static void meet(Player a, Player b, String room, int[] partyA, int[] partyB, long delay) throws Exception {
        frames(300); // the dig
        for (int presses = 0; presses < 120 && !(room.equals(a.map()) && room.equals(b.map())); presses++) {
            tap(a, Button.A, b, Button.A);
        }
        frames(120); // walked in (a map read mid-load is null: read once it settled)
        for (int i = 0; i < 20 && !(room.equals(a.map()) && room.equals(b.map())); i++) frames(15);
        assertThat(a.map()).isEqualTo(room);
        assertThat(b.map()).isEqualTo(room);
        // pret maps/TradeCenter.asm: the console is talked to from (3,4) facing right or (6,4) facing left; the
        // friend stands on the other seat, so a seat still out of reach after 12 steps is the friend's.
        int[] seatA = {6, 4}, seatB = {6, 4};
        for (int i = 0; i < 30; i++) {
            if (i == 12 && toward(a, seatA[0], seatA[1]) != null) seatA = new int[] {3, 4};
            if (i == 12 && toward(b, seatB[0], seatB[1]) != null) seatB = new int[] {3, 4};
            Button ma = toward(a, seatA[0], seatA[1]), mb = toward(b, seatB[0], seatB[1]);
            if (ma == null && mb == null) break;
            tap(a, ma, b, mb);
        }
        tap(a, seatA[0] == 6 ? Button.LEFT : Button.RIGHT, b, seatB[0] == 6 ? Button.LEFT : Button.RIGHT);
        tap(a, Button.A, b, Button.A); // talk to the console: "PLEASE WAIT!"
        boolean exchanged = false;
        for (int s = 0; s < 120 && !exchanged; s++) {
            Thread.sleep(1000);
            exchanged = Arrays.equals(a.party(a.at().otCount()), partyB) && Arrays.equals(b.party(b.at().otCount()), partyA);
        }
        assertThat(exchanged).as("both see the other's party (%d ms)", delay).isTrue();
    }

    @ParameterizedTest(name = "{0} {1} ms")
    @CsvSource({"CxC, 0", "CxC, 5", "CxS, 2", "GxS, 2"})
    void trade(String pair, long delay) throws Exception {
        String[] users = users(pair).split(",");
        Player a = boot("a", users[0], "TRADE"), b = boot("b", users[1], "TRADE");
        ScheduledExecutorService net = null;
        try {
            int[] partyA = a.party(a.at().partyCount()), partyB = b.party(b.at().partyCount());
            byte[] monA = a.host.readBytes(a.at().partyCount() + 8, 48), monB = b.host.readBytes(b.at().partyCount() + 8, 48);
            net = wire(a.host, b.host, delay);
            meet(a, b, "TRADE_CENTER", partyA, partyB, delay);
            // Each offers their first Pokémon: A, TRADE (right of STATS), then TRADE in the confirm box.
            frames(120);
            tap(a, Button.A, b, Button.A);
            tap(a, Button.RIGHT, b, Button.RIGHT);
            tap(a, Button.A, b, Button.A);
            frames(120);
            tap(a, Button.A, b, Button.A);
            boolean gotA = false, gotB = false; // each side counted once readable
            for (int i = 0; i < 160 && !(gotA && gotB); i++) {
                frames(30);
                // out of any stats screen late on: its WRAM bank hides the party
                if (i < 120) tap(a, Button.A, b, Button.A);
                else tap(a, Button.B, b, Button.B);
                int[] nowA = a.party(a.at().partyCount()), nowB = b.party(b.at().partyCount());
                gotB |= nowA != null && has(a, monB) && nowA[0] == partyA[0];
                gotA |= nowB != null && has(b, monA) && nowB[0] == partyB[0];
            }
            assertThat(gotA && gotB).as("each has the other's first Pokémon").isTrue();
        } finally {
            if (net != null) net.shutdownNow();
            a.host.shutdown();
            b.host.shutdown();
        }
    }

    /** The byte at, or -1 while another WRAM bank is in. */
    private static int at(Player p, int addr) {
        byte[] v = p.host.readBytes(addr, 1);
        return v == null ? -1 : v[0] & 0xFF;
    }

    /** Own species and HP against the peer's view of them: {species, hp, enemy species, enemy hp}, or null. */
    private static int[] fighters(Player p) {
        byte[] me = p.host.readBytes(p.at().monHp(), 2), foe = p.host.readBytes(p.at().enemyHp(), 2);
        int mine = at(p, p.at().mon()), theirs = at(p, p.at().enemy());
        if (me == null || foe == null || mine < 0 || theirs < 0) return null;
        return new int[] {mine, (me[0] & 0xFF) << 8 | me[1] & 0xFF, theirs, (foe[0] & 0xFF) << 8 | foe[1] & 0xFF};
    }

    /** A link battle, three minutes of it at most: both in it, in step, the same blows landing on both. */
    @ParameterizedTest(name = "{0} {1} ms")
    @CsvSource({"CxC, 2", "CxS, 5"})
    void battle(String pair, long delay) throws Exception {
        String[] users = users(pair).split(",");
        Player a = boot("a", users[0], "BATTLE"), b = boot("b", users[1], "BATTLE");
        ScheduledExecutorService net = null;
        try {
            int[] partyA = a.party(a.at().partyCount()), partyB = b.party(b.at().partyCount());
            net = wire(a.host, b.host, delay);
            meet(a, b, "COLOSSEUM", partyA, partyB, delay);
            // A through every text and menu (FIGHT, the first move); a fainted fighter picks the next one down.
            boolean started = false, ended = false;
            int hits = 0, streak = 0, worst = 0, downA = 1, downB = 1, out = 0;
            int[] lastA = null;
            for (int s = 0; s < 180 && !ended; s++) {
                frames(30);
                int[] fa = fighters(a), fb = fighters(b);
                boolean faintA = fa != null && at(a, a.at().mode()) > 0 && fa[1] == 0, faintB = fb != null && at(b, b.at().mode()) > 0 && fb[1] == 0;
                if (faintA || faintB) {
                    for (int i = 0; i < Math.max(faintA ? downA : 0, faintB ? downB : 0); i++)
                        tap(a, faintA && i < downA ? Button.DOWN : null, b, faintB && i < downB ? Button.DOWN : null);
                    if (faintA) downA = downA % 5 + 1;
                    if (faintB) downB = downB % 5 + 1;
                }
                tap(a, Button.A, b, Button.A);
                int ma = at(a, a.at().mode()), mb = at(b, b.at().mode());
                if (ma > 0 && mb > 0) started = true;
                out = started && ma == 0 && mb == 0 ? out + 1 : 0;
                if (out == 3) ended = true; // three readings in a row: a transition reads 0 for a moment
                if (!started || ended || (fa = fighters(a)) == null || (fb = fighters(b)) == null) continue;
                // Each sees the other's fighter as the other has it (HP bars may lag a second or two).
                boolean same = fa[0] == fb[2] && fa[1] == fb[3] && fb[0] == fa[2] && fb[1] == fa[3];
                streak = same ? 0 : streak + 1;
                worst = Math.max(worst, streak);
                if (same) {
                    if (lastA != null && (lastA[1] != fa[1] || lastA[3] != fa[3])) hits++;
                    lastA = fa;
                }
            }
            assertThat(started).as("both in the battle").isTrue();
            assertThat(worst).as("never out of step for 10 s").isLessThan(10);
            assertThat(hits).as("blows landed the same on both").isGreaterThan(0);
            if (ended) {
                int ra = at(a, a.at().result()), rb = at(b, b.at().result());
                assertThat((ra & 0xF) + (rb & 0xF)).as("one won, one lost (or both drew)").isIn(1, 4);
            }
        } finally {
            if (net != null) net.shutdownNow();
            a.host.shutdown();
            b.host.shutdown();
        }
    }

    /** Nobody answers a transfer: after 5 s the cable comes out, cut runs, and the console plays on. */
    @Test
    void aSilentPeerUnplugsTheCable() throws Exception {
        Player a = boot("a", users("CxC").split(",")[0], "TRADE");
        try {
            AtomicBoolean cut = new AtomicBoolean();
            a.host.plugNetwork(m -> {}, () -> cut.set(true));
            frames(300); // the dig
            for (int i = 0; i < 60 && !cut.get(); i++) tap(a, Button.A); // the receptionist, the save: then a transfer
            for (int s = 0; s < 15 && !cut.get(); s++) Thread.sleep(1000);
            assertThat(cut).isTrue();
            assertThat(a.host.isLinked()).isFalse();
            int[] before = a.xy();
            assertThat(a.host.status().paused()).isFalse();
            assertThat(before).isNotNull(); // its thread answers: it runs on
        } finally {
            a.host.shutdown();
        }
    }

    /** The party holds this exact Pokémon: identity only (species, item, moves, OT ID, exp; DVs). */
    private static boolean has(Player p, byte[] mon) {
        byte[] all = p.host.readBytes(p.at().partyCount() + 8, 6 * 48);
        if (all == null) return false;
        for (int i = 0; i < 6; i++) {
            int o = i * 48;
            if (Arrays.equals(all, o, o + 11, mon, 0, 11) && Arrays.equals(all, o + 0x15, o + 0x17, mon, 0x15, 0x17)) return true;
        }
        return false;
    }
}

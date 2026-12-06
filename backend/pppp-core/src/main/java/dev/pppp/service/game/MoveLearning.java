package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.PartyMon;
import dev.pppp.service.PlayerConsoles;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * The move a Pokémon is learning, with its stats and description, and the four it knows while the game asks which
 * one to forget (Gold, Silver, Crystal). Every way of learning a move (level-up in and out of battle, evolution, TMs and
 * HMs, Crystal's tutor) runs pret's LearnMove (engine/pokemon/learn.asm, bank 1). {@link #patch} adds two stubs to bank
 * 1's free tail: one around LearnMove's {@code call ForgetMove} that marks the asking with two magic bytes in
 * wUnusedMapBuffer and zeroes wListMoves_MoveIndicesBuffer (ForgetMove fills it once the player said yes, so empty =
 * "Delete an older move?" and filled = the "Which move should be forgotten?" menu, cursor in wMenuCursorY), the other
 * at LearnMove.learn counting each move learned in the byte after them. {@link #hook} reads those every frame.
 * Sent as MOVE_LEARNING {user, state asking|choosing|closed|learned, species, mon, level, move, moves, cursor}.
 */
@Service
public class MoveLearning {
    private static final Logger log = LoggerFactory.getLogger(MoveLearning.class);

    /**
     * WRAM, from pokecrystal11.sym and pokegold.sym (= pokesilver.sym): wUnusedMapBuffer (24 bytes nothing reads),
     * wCurPartyMon, wPutativeTMHMMove (wListMoves_MoveIndicesBuffer is the 4 bytes before it), wMenuCursorY,
     * wPartyMon1Species.
     */
    record Layout(int mark, int curPartyMon, int putative, int cursor, int party) {}

    static final Layout CRYSTAL = new Layout(0xC7E8, 0xD109, 0xD262, 0xCFA9, 0xDCDF),
            GOLD_SILVER = new Layout(0xC6E8, 0xD005, 0xD14D, 0xCEE0, 0xDA2A);
    static final int MAGIC_1 = 0x50, MAGIC_2 = 0x4D, MON_SIZE = 0x30, MON_MOVES = 2, MON_PP = 0x17, MON_LEVEL = 0x1F;
    /** Where the stubs go: bank 1's last bytes (zeros in all three games; the code ends at $747B / $754E / $7514). */
    static final int ASK_STUB = 0x7FC0, LEARN_STUB = 0x7FE0;

    /** One reading: state, party slot, the move, the four known (ids) and their PP bytes, the menu's cursor (0-3, -1 none). */
    public record Moment(String state, int slot, int species, int level, int move, int[] moves, int[] pp, int cursor) {}

    private final ProgressTracker progress;
    private final ApplicationEventPublisher events;

    public MoveLearning(PlayerConsoles consoles, ProgressTracker progress, ApplicationEventPublisher events) {
        this.progress = progress;
        this.events = events;
        consoles.onLearn((userId, moment) -> Thread.ofVirtual().start(() -> send(userId, moment)));
    }

    private void send(String userId, Moment m) {
        try {
            PokemonGen2 game = progress.gen2(userId);
            if (game == null) return;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("user", userId);
            data.put("state", m.state());
            if (!"closed".equals(m.state())) {
                data.put("species", m.species());
                data.put("mon", game.speciesName(m.species()));
                data.put("level", m.level());
                data.put("move", card(game, m.move(), game.movePp(m.move())));
                List<Map<String, Object>> known = new ArrayList<>();
                for (int i = 0; i < m.moves().length; i++) {
                    Map<String, Object> c = card(game, m.moves()[i], m.pp()[i]);
                    if (c != null) known.add(c);
                }
                data.put("moves", known);
                data.put("cursor", m.cursor());
            }
            events.publishEvent(new LiveEvent("MOVE_LEARNING", data));
        } catch (RuntimeException e) {
            log.warn("Could not tell {} about the move being learned", userId, e);
        }
    }

    private static Map<String, Object> card(PokemonGen2 game, int move, int pp) {
        PartyMon.Detail.MoveInfo info = game.moveInfo(move, pp);
        if (info == null) return null;
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", game.moveName(move));
        c.put("type", game.moveType(move));
        c.put("category", info.category());
        c.put("power", info.power());
        c.put("accuracy", info.accuracy());
        c.put("pp", info.pp());
        c.put("maxPp", info.maxPp());
        c.put("description", info.description());
        return c;
    }

    /**
     * Bank 1: LearnMove's {@code push de; call ForgetMove; pop de; jp c} calls the asking stub instead, and its .learn
     * ({@code ld a, [wPutativeTMHMMove]; ld [hl], a}) calls the learning stub, which loads the same byte. Found by
     * their bytes; the ROM is returned as it was when they are not there (not Gold, Silver or Crystal) or the tail
     * is taken.
     */
    public static byte[] patch(byte[] rom) {
        Boolean crystal = crystal(rom);
        if (crystal == null) return rom;
        Layout at = crystal ? CRYSTAL : GOLD_SILVER;
        int site = -1;
        for (int i = 0x4000; i + 9 <= 0x8000; i++) {
            if (u8(rom, i) == 0x05 && u8(rom, i + 1) == 0x20 && u8(rom, i + 2) == 0xF8 && u8(rom, i + 3) == 0xD5
                    && u8(rom, i + 4) == 0xCD && u8(rom, i + 7) == 0xD1 && u8(rom, i + 8) == 0xDA) {
                if (site >= 0) return rom; // not the one place we expected
                site = i;
            }
        }
        if (site < 0) return rom;
        int forget = u8(rom, site + 5) | u8(rom, site + 6) << 8, learn = -1;
        for (int i = site + 9; i < site + 0x50; i++) {
            if (u8(rom, i) == 0xFA && (u8(rom, i + 1) | u8(rom, i + 2) << 8) == at.putative() && u8(rom, i + 3) == 0x77) {
                learn = i;
                break;
            }
        }
        if (learn < 0) return rom;
        for (int i = ASK_STUB; i < 0x8000; i++) if (rom[i] != 0) return rom;
        int buffer = at.putative() - 4, mark = at.mark();
        byte[] ask = {
            (byte) 0xE5,                                            // push hl (ForgetMove takes it)
            0x3E, MAGIC_1, (byte) 0xEA, lo(mark), hi(mark),         // ld [mark], MAGIC_1
            0x3E, MAGIC_2, (byte) 0xEA, lo(mark + 1), hi(mark + 1), // ld [mark + 1], MAGIC_2
            (byte) 0xAF, 0x21, lo(buffer), hi(buffer),              // xor a; ld hl, wListMoves_MoveIndicesBuffer
            0x22, 0x22, 0x22, 0x77,                                 // zero its 4 bytes
            (byte) 0xE1, (byte) 0xCD, lo(forget), hi(forget),       // pop hl; call ForgetMove
            (byte) 0xF5, (byte) 0xAF, (byte) 0xEA, lo(mark), hi(mark), (byte) 0xF1, // keep its carry, unmark
            (byte) 0xC9};
        byte[] learned = {
            (byte) 0xE5, 0x21, lo(mark + 2), hi(mark + 2), 0x34, (byte) 0xE1, // inc [mark + 2]
            (byte) 0xFA, lo(at.putative()), hi(at.putative()), (byte) 0xC9};  // ld a, [wPutativeTMHMMove]
        byte[] out = rom.clone();
        System.arraycopy(ask, 0, out, ASK_STUB, ask.length);
        System.arraycopy(learned, 0, out, LEARN_STUB, learned.length);
        out[site + 5] = lo(ASK_STUB);
        out[site + 6] = hi(ASK_STUB);
        out[learn] = (byte) 0xCD;
        out[learn + 1] = lo(LEARN_STUB);
        out[learn + 2] = hi(LEARN_STUB);
        return out;
    }

    /**
     * HMs can be forgotten like any move: ForgetMove's {@code call IsHMMove; pop bc; pop de; ld a, d; jr c, .hmmove}
     * (bank 1, the only {@code C1 D1 7A 38 04} there) loses its jump, so "HM moves can't be forgotten now." never
     * shows. The ROM is returned as it was when the bytes are not found exactly once.
     */
    public static byte[] forgetHms(byte[] rom) {
        if (crystal(rom) == null) return rom;
        int site = -1;
        for (int i = 0x4000; i + 5 <= 0x8000; i++) {
            if (u8(rom, i) == 0xC1 && u8(rom, i + 1) == 0xD1 && u8(rom, i + 2) == 0x7A && u8(rom, i + 3) == 0x38
                    && u8(rom, i + 4) == 0x04) {
                if (site >= 0) return rom;
                site = i;
            }
        }
        if (site < 0) return rom;
        byte[] out = rom.clone();
        out[site + 3] = 0; // nop
        out[site + 4] = 0; // nop
        return out;
    }

    /** A frame hook (emulator thread: out must hand off) reading what {@link #patch} marks. */
    public static Consumer<Bus> hook(Consumer<Moment> out) {
        return new Consumer<>() {
            Boolean crystal;
            int counter = -1;
            boolean open, waited;
            Moment last;

            @Override
            public void accept(Bus bus) {
                if (crystal == null) crystal = PokecenterDig.crystal(bus);
                if (crystal == null) {
                    crystal = Boolean.FALSE;
                    counter = Integer.MIN_VALUE; // not Gen 2: never look again
                }
                if (counter == Integer.MIN_VALUE) return;
                Layout at = crystal ? CRYSTAL : GOLD_SILVER;
                int count = bus.getByte(at.mark() + 2) & 0xFF;
                boolean asking = (bus.getByte(at.mark()) & 0xFF) == MAGIC_1 && (bus.getByte(at.mark() + 1) & 0xFF) == MAGIC_2;
                if (count == counter && !asking && !open) return;
                if (bus.wramBank() != 1) return; // the party is in bank 1: wait for a frame that has it in
                if (counter >= 0 && count != counter) {
                    Moment m = read(bus, at, "learned");
                    boolean known = m != null && Arrays.stream(m.moves()).anyMatch(id -> id == m.move());
                    // the stub counts just before LearnMove writes the move: a frame may end in between, look once more
                    if (!known && !waited) {
                        waited = true;
                        return;
                    }
                    if (known) out.accept(m);
                }
                waited = false;
                counter = count;
                if (asking) {
                    Moment m = read(bus, at, null);
                    if (m != null && !same(m, last)) out.accept(last = m);
                    open = true;
                } else if (open) {
                    open = false;
                    last = null;
                    out.accept(new Moment("closed", -1, 0, 0, 0, new int[0], new int[0], -1));
                }
            }
        };
    }

    private static Moment read(Bus bus, Layout at, String state) {
        int slot = bus.getByte(at.curPartyMon()) & 0xFF;
        if (slot > 5) return null;
        int mon = at.party() + slot * MON_SIZE;
        int[] moves = new int[4], pp = new int[4];
        for (int i = 0; i < 4; i++) {
            moves[i] = bus.getByte(mon + MON_MOVES + i) & 0xFF;
            pp[i] = bus.getByte(mon + MON_PP + i) & 0xFF;
        }
        int cursor = -1;
        if (state == null) {
            boolean choosing = (bus.getByte(at.putative() - 4) & 0xFF) != 0; // ForgetMove copied the moves in
            state = choosing ? "choosing" : "asking";
            if (choosing) cursor = Math.clamp((bus.getByte(at.cursor()) & 0xFF) - 1, 0, 3);
        }
        return new Moment(state, slot, bus.getByte(mon) & 0xFF, bus.getByte(mon + MON_LEVEL) & 0xFF,
                bus.getByte(at.putative()) & 0xFF, moves, pp, cursor);
    }

    private static boolean same(Moment a, Moment b) {
        return b != null && a.state().equals(b.state()) && a.slot() == b.slot() && a.move() == b.move()
                && a.cursor() == b.cursor() && Arrays.equals(a.moves(), b.moves());
    }

    /** Crystal (true), Gold or Silver (false) by the ROM header's title; null for anything else. */
    static Boolean crystal(byte[] rom) {
        if (rom.length < 0x8000) return null;
        String t = new String(rom, 0x134, 15, StandardCharsets.US_ASCII);
        return t.equals("PM_CRYSTAL\0BYTE") ? Boolean.TRUE
                : t.equals("POKEMON_GLDAAUE") || t.equals("POKEMON_SLVAAXE") ? Boolean.FALSE : null;
    }

    private static int u8(byte[] rom, int i) {
        return rom[i] & 0xFF;
    }

    private static byte lo(int v) {
        return (byte) v;
    }

    private static byte hi(int v) {
        return (byte) (v >> 8);
    }
}

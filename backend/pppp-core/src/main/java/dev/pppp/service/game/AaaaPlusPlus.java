package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * AAAA++: unlocked once a player has beaten AAAA+ all 11 times (claimed every AAAA+ reward). Mt. Silver's Red returns
 * as AAAA++ with all six Pokémon at Lv 121 (0x79), perfect DVs (15/15/15/15) and still shiny (shinyPerfect), held items and anti-setup movesets
 * (V1Red.PLUS_PLUS_RECORD), glitched MissingNo.-inspired overworld/battle/Pokémon sprites (still recognizable as Red
 * and his team), glitched dialogue, and glitched credits after a win. The first win pays out a Shiny Porygon2 knowing
 * Tri Attack, unlocks the "aaaa-plus-plus" achievement, and glitches the winner's live ghost sprite for other players.
 */
public final class AaaaPlusPlus {
    private AaaaPlusPlus() {}

    /** Gift id in the Mystery Gift queue for the first AAAA++ win. */
    public static final String GIFT = "aaaa-plus-plus";
    public static final String REWARD = "Porygon2";
    public static final int REWARD_DEX = 233;
    public static final int LEVEL = 50;
    public static final List<String> MOVES = List.of("Tri Attack", "Recover", "Ice Beam", "Zap Cannon");

    /** The Pokémon a gift id names (MysteryGifts), or null when it is not the AAAA++ reward. */
    static GiftMon.Spec spec(String giftId) {
        return GIFT.equals(giftId) ? new GiftMon.Spec(REWARD, LEVEL, MOVES, false, true) : null;
    }

    /** pret constants/trainer_constants.asm RED; SILVER_CAVE_ROOM_3 is in map group 3 in all three games. */
    private static final int RED = 0x3F, GROUP = 3;
    /** pret constants/event_flags.asm, the same in all three: set, Red's object is hidden. */
    private static final int RED_IN_MT_SILVER = 1890;
    /** Red's object: object_event's palette << 4 | type byte, 18 bytes into the events; PAL_NPC_RED. */
    private static final int OBJECT_PALETTE = 0x12, PAL_NPC_RED = 0x80;
    /** Byte offsets in the Red script: writetext RedSeenText's operand, disappear SILVERCAVEROOM3_RED. */
    private static final int SEEN_TEXT = 6, DISAPPEAR = 0x24;
    /**
     * Glitched MissingNo.-style seen text in a zero tail of the script's bank (≤ 0x40 bytes, ≤ 18 tiles per line):
     * "0x79 PKMN♂?♀..." / "SUMMIT PKMN ERR++".
     */
    static final byte[] SEEN = PokecenterDig.text(
            "0x79 ", 0xE1, 0xE2, 0xEF, 0xE6, 0xF5, "...", 0x4F,
            "SUMMIT ", 0xE1, 0xE2, " ERR", AaaaPlus.PLUS_CHAR, AaaaPlus.PLUS_CHAR, 0x57);

    /** Glitched credits name written over pppp.rom.credits after a win over AAAA++. */
    public static final String CREDITS_NAME = "O?R?S S?M?T";

    private static final int[][][] CREDITS_PAL_START = {{{31, 0, 31}, {31, 25, 0}, {11, 14, 31}, {7, 7, 7}},
            {{31, 31, 31}, {29, 8, 27}, {15, 24, 12}, {7, 7, 7}}};
    private static final int[] CREDITS_PALS = {4 * 3 * 4 * 2, 4 * 4 * 2};

    /** The enemy's 7x7 picture in VRAM bank 0 (pret: vTiles2, $9000; $8000 holds the objects' tiles). */
    private static final int FRONTPIC_VRAM = 0x9000, FRONTPIC_TILES = 49;
    /** Where the battle draws it: hlcoord 12, 0 of a 20-wide wTilemap, tile ids counting down its columns. */
    private static final int PIC_COLUMN = 12, PIC_SIDE = 7, SCREEN_COLUMNS = 20;
    /** PAL_BATTLE_BG_ENEMY, and the flash's colours (RGB555). */
    private static final int ENEMY_PALETTE = 1, FLASH_MAGENTA = 31 | 4 << 5 | 20 << 10, FLASH_CYAN = 28 << 5 | 28 << 10;

    /**
     * Red as AAAA++: TrainerClassDVs' RED entry maxed (0xFF, 0xFF), his Pokémon shiny with them (shinyPerfect), his TrainerPalettes entry glitched,
     * his glitched seen text, `disappear` as `pause 1` (he stays), his object on PAL_NPC_ROCK (SLOT 7), and the font's
     * Ö redrawn as +. Returns the same array when anything is not where expected.
     */
    public static byte[] patch(byte[] rom) {
        AaaaPlus.Layout at = AaaaPlus.layout(rom);
        if (at == null) return rom;
        int dvs = at.dvs() + (RED - 1) * 2, pal = at.palettes() + RED * 4, s = at.script(), ev = at.events() + OBJECT_PALETTE;
        if ((rom[dvs] & 0xFF) != 0xFD || (rom[dvs + 1] & 0xFF) != 0xDE) return rom;
        if ((rom[s + SEEN_TEXT - 1] & 0xFF) != 0x4C || (rom[s + DISAPPEAR] & 0xFF) != at.disappear()) return rom;
        if ((rom[ev] & 0xFF) != PAL_NPC_RED) return rom;
        int bank = s / 0x4000 * 0x4000, text = bank + 0x4000 - 0x40;
        for (int i = text; i < bank + 0x4000; i++) if (rom[i] != 0) return rom;

        byte[] out = rom.clone();
        out[dvs] = (byte) 0xFF;
        out[dvs + 1] = (byte) 0xFF;
        for (int i = 0; i < 4; i += 2) {
            int v = out[pal + i] & 0xFF | (out[pal + i + 1] & 0xFF) << 8;
            int g = glitchColor(v);
            out[pal + i] = (byte) g;
            out[pal + i + 1] = (byte) (g >> 8);
        }
        System.arraycopy(SEEN, 0, out, text, SEEN.length);
        out[s + SEEN_TEXT] = (byte) (0x4000 + text % 0x4000);
        out[s + SEEN_TEXT + 1] = (byte) ((0x4000 + text % 0x4000) >> 8);
        out[s + DISAPPEAR] = (byte) at.pause();
        out[s + DISAPPEAR + 1] = 1;
        out[ev] = (byte) (0x80 | AaaaPlus.SLOT << 4);
        AaaaPlus.plusGlyph(out);
        shinyPerfect(out, at);
        return out;
    }

    /** CheckShininess (engine/gfx/color.asm, bank 2; bc: the DVs' address), the same 32 bytes in all three games. */
    private static final byte[] CHECK_SHININESS = bytes(0x69, 0x60, 0x7E, 0xE6, 0x20, 0x28, 0x17, 0x2A, 0xE6, 0x0F, 0xFE, 0x0A,
            0x20, 0x10, 0x7E, 0xE6, 0xF0, 0xFE, 0xA0, 0x20, 0x09, 0x7E, 0xE6, 0x0F, 0xFE, 0x0A, 0x20, 0x02, 0x37, 0xC9, 0xA7, 0xC9);

    /**
     * A shiny needs 10 in Defense, Speed and Special, so perfect DVs never are one. This rewrites CheckShininess in its own
     * bytes to say yes to them too, for wEnemyMonDVs in a battle against class RED only: the player's own perfect
     * Pokémon stay as they were. Nothing changes when the routine is not the expected one.
     */
    private static void shinyPerfect(byte[] rom, AaaaPlus.Layout at) {
        int routine = PokecenterDig.indexOf(rom, CHECK_SHININESS, 0);
        if (routine < 0) return;
        int trainerClass = at.battleMode() + 2, enemyDvs = at == AaaaPlus.CRYSTAL ? 0x0C : 0xF5; // $D20C, $D0F5
        byte[] code = bytes(
                0x69, 0x60, 0x2A, 0x66, 0x6F,                // hl = bc; l = Atk/Def, h = Spd/Spc
                0x7D, 0xA4, 0x3C, 0x20, 0x08,                // both $FF? else .normal
                0xFA, trainerClass & 0xFF, trainerClass >> 8, // ld a, [wOtherTrainerClass]
                0xA9, 0xFE, RED ^ enemyDvs, 0x28, 0x0A,      // xor c; cp RED ^ LOW(wEnemyMonDVs); jr z, .shiny
                0x7D, 0xE6, 0x2F, 0xEE, 0x2A, 0xC0,          // .normal: Atk has bit 1 and Def is 10, else ret (no carry)
                0x7C, 0xEE, 0xAA, 0xC0,                      // Spd and Spc are 10, else ret (no carry)
                0x37, 0xC9);                                 // .shiny: scf; ret
        System.arraycopy(code, 0, rom, routine, code.length);
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    /** RGB555 channel-rotated & XOR'd MissingNo.-style glitch color. */
    static int glitchColor(int rgb555) {
        int r = rgb555 & 0x1F, g = rgb555 >> 5 & 0x1F, b = rgb555 >> 10 & 0x1F;
        return ((b ^ 0x1A) | ((r ^ 0x0D) << 5) | ((g ^ 0x15) << 10)) & 0x7FFF;
    }

    /**
     * The glitched credits that roll after a win over AAAA++: CreditsPalettes corrupted with MissingNo.-style glitch
     * colours, the credits name replaced with a glitched string, and the titles above it missing letters the same way.
     */
    public static byte[] credits(byte[] rom, String named) {
        byte[] out = rom.clone();
        for (int k = 0; k < CREDITS_PAL_START.length; k++) {
            byte[] start = new byte[8];
            for (int i = 0; i < 4; i++) {
                int[] c = CREDITS_PAL_START[k][i];
                int v = c[0] | c[1] << 5 | c[2] << 10;
                start[i * 2] = (byte) v;
                start[i * 2 + 1] = (byte) (v >> 8);
            }
            int pals = indexOf(out, start);
            if (pals < 0 || pals + CREDITS_PALS[k] > out.length) continue;
            for (int i = pals; i < pals + CREDITS_PALS[k]; i += 2) {
                int v = out[i] & 0xFF | (out[i + 1] & 0xFF) << 8;
                int g = glitchColor(v ^ ((i - pals) * 0x123 & 0x7FFF));
                out[i] = (byte) g;
                out[i + 1] = (byte) (g >> 8);
            }
            break;
        }
        String was = named == null ? null : Credits.line(named);
        int at = was == null ? -1 : indexOf(out, Credits.encode(was));
        if (at >= 0) {
            byte[] glitched = Credits.encode("  " + CREDITS_NAME + "@");
            if (glitched.length <= was.length()) System.arraycopy(glitched, 0, out, at, glitched.length);
            Credits.glitchTitles(out, at);
        }
        return out;
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return i;
        }
        return -1;
    }

    /**
     * Frame hook for AAAA++ (one per console; no-op until on is true):
     * 1. Silver Cave Room 2: unhides Red so he is always waiting on the summit.
     * 2. Silver Cave Room 3 (overworld): applies a glitched MissingNo.-style palette and live tile glitch to Red's
     *    overworld sprite in VRAM while keeping him recognizable; eyes go pure red when speaking.
     * 3. Battle against class RED: snapshots the 7x7 enemy frontpic (both Red's trainer pic and every enemy Pokémon's
     *    sprite) in VRAM bank 0 ($9000) and has it collapse over and over (glitchFrontpic), flashing its colours.
     */
    public static Consumer<Bus> hook(BooleanSupplier on, byte[] gfx, Runnable seen) {
        return new Consumer<>() {
            AaaaPlus.Layout at;
            boolean known, told;
            int vram = -1, vramBank; // where his tile 0 is, -1 unknown
            int tick;
            byte[] drawn = gfx; // his tiles as this hook last left them in VRAM
            boolean flashed; // the enemy palette is in the flash's colours
            final Picture enemy = new Picture(PIC_SIDE, true);

            @Override
            public void accept(Bus bus) {
                if (!on.getAsBoolean()) return;
                if (!known) {
                    known = true;
                    Boolean crystal = PokecenterDig.crystal(bus);
                    at = crystal == null ? null : crystal ? AaaaPlus.CRYSTAL : AaaaPlus.GOLD_SILVER;
                }
                if (at == null || bus.wramBank() != 1) return;
                tick++;

                int battleMode = bus.getByte(at.battleMode()) & 0xFF;
                int trainerClass = bus.getByte(at.battleMode() + 2) & 0xFF;
                if (battleMode == 2 && trainerClass == RED) {
                    glitchBattleFrontpic(bus);
                    return;
                }
                enemy.forget();
                flash(bus, false);

                if (bus.getByte(at.mapGroup()) == GROUP && bus.getByte(at.mapGroup() + 1) == at.map() - 1) unhide(bus);
                if (bus.getByte(at.mapGroup()) != GROUP || bus.getByte(at.mapGroup() + 1) != at.map()) {
                    vram = -1;
                    return;
                }
                if (!told) {
                    told = true;
                    seen.run();
                }
                if (battleMode != 0) return;
                boolean speaking = bus.getByte(at.scriptRunning()) != 0;
                overworldPalette(bus, speaking);
                overworldSprite(bus, speaking);
            }

            private void unhide(Bus bus) {
                int flag = (at == AaaaPlus.CRYSTAL ? 0xDA72 : 0xD7B7) + RED_IN_MT_SILVER / 8;
                bus.setByte(flag, bus.getByte(flag) & ~(1 << RED_IN_MT_SILVER % 8));
            }

            private void overworldPalette(Bus bus, boolean speaking) {
                int svbk = bus.getByte(0xFF70);
                if (at.palBank() != 0) bus.setByte(0xFF70, at.palBank());
                int[] hw = null;
                int phase = (tick / 12) & 3;
                int[] accents = {0x7C1F, 0x03FF, 0x001F, 0x7FE0}; // magenta, cyan, red, yellow in RGB555
                for (int buffer : new int[] {at.obPals1(), at.obPals2()}) {
                    int[] colours = new int[4];
                    for (int c = 0; c < 4; c++) {
                        int v = bus.getByte(buffer + c * 2) | bus.getByte(buffer + c * 2 + 1) << 8;
                        colours[c] = c == 0 ? v : glitchColor(v);
                    }
                    colours[2] = speaking ? AaaaPlus.RED_COLOUR : accents[phase];
                    for (int c = 0; c < 4; c++) {
                        bus.setByte(buffer + AaaaPlus.SLOT * 8 + c * 2, colours[c] & 0xFF);
                        bus.setByte(buffer + AaaaPlus.SLOT * 8 + c * 2 + 1, colours[c] >> 8);
                    }
                    hw = colours;
                }
                if (at.palBank() != 0) bus.setByte(0xFF70, svbk);
                bus.setByte(0xFF6A, 0x80 | AaaaPlus.SLOT * 8);
                for (int c = 0; c < 4; c++) {
                    bus.setByte(0xFF6B, hw[c] & 0xFF);
                    bus.setByte(0xFF6B, hw[c] >> 8);
                }
            }

            private void overworldSprite(Bus bus, boolean speaking) {
                if (tick % 8 != 0 && !speaking) return;
                // A menu, a battle or the credits put their own tiles there: only ever draw over his.
                if (vram < 0 || !holds(bus, vram, vramBank, drawn)) findOverworld(bus);
                if (vram < 0) return;
                drawn = glitchOverworldTiles(gfx, (tick / 8) & 7, speaking);
                int vbk = bus.getByte(0xFF4F) & 1;
                bus.setByte(0xFF4F, vramBank);
                for (int i = 0; i < drawn.length; i++) bus.setByte(vram + i, drawn[i] & 0xFF);
                bus.setByte(0xFF4F, vbk);
            }

            private void findOverworld(Bus bus) {
                vram = -1;
                for (int bank = 0; bank < 2 && vram < 0; bank++) {
                    for (int a = 0x8000; a <= 0x9000 - 12 * 16; a += 16) {
                        if (holds(bus, a, bank, gfx)) {
                            vram = a;
                            vramBank = bank;
                            break;
                        }
                    }
                }
            }

            /** Whether his tiles 0-3 and 8 are at address in that VRAM bank. */
            private boolean holds(Bus bus, int address, int bank, byte[] tiles) {
                int vbk = bus.getByte(0xFF4F) & 1;
                bus.setByte(0xFF4F, bank);
                boolean ok = true;
                for (int t : new int[] {0, 1, 2, 3, 8}) {
                    for (int i = 0; i < 16 && ok; i++) ok = bus.getByte(address + t * 16 + i) == (tiles[t * 16 + i] & 0xFF);
                }
                bus.setByte(0xFF4F, vbk);
                return ok;
            }

            private void glitchBattleFrontpic(Bus bus) {
                if (!picOnScreen(bus)) { // the Pack and the party screen load their own tiles there
                    flash(bus, false);
                    return;
                }
                enemy.draw(bus, tick);
                flash(bus, flashes(tick));
            }

            /**
             * The enemy picture's two middle colours (BG palette 1) in magenta and cyan, or back to the game's. Only the
             * hardware's: wBGPals2 keeps what the game wants shown, so going back is copying it.
             */
            private void flash(Bus bus, boolean show) {
                if (!show && !flashed) return;
                flashed = show;
                int[] colours = {FLASH_MAGENTA, FLASH_CYAN};
                if (!show) {
                    int svbk = bus.getByte(0xFF70), from = at.obPals2() - 0x40 + ENEMY_PALETTE * 8 + 2; // wBGPals2
                    if (at.palBank() != 0) bus.setByte(0xFF70, at.palBank());
                    for (int c = 0; c < 2; c++) colours[c] = bus.getByte(from + c * 2) | bus.getByte(from + c * 2 + 1) << 8;
                    if (at.palBank() != 0) bus.setByte(0xFF70, svbk);
                }
                bus.setByte(0xFF68, 0x80 | ENEMY_PALETTE * 8 + 2); // BCPS, auto-increment
                for (int c : colours) {
                    bus.setByte(0xFF69, c & 0xFF);
                    bus.setByte(0xFF69, c >> 8);
                }
            }

            /** Most of the enemy picture's box shows its own tiles (Crystal's animations swap some for others). */
            private boolean picOnScreen(Bus bus) {
                int tilemap = at == AaaaPlus.CRYSTAL ? 0xC4A0 : 0xC3A0, shown = 0; // wTilemap
                for (int i = 0; i < FRONTPIC_TILES; i++) {
                    if (bus.getByte(tilemap + i % PIC_SIDE * SCREEN_COLUMNS + PIC_COLUMN + i / PIC_SIDE) == i) shown++;
                }
                return shown > FRONTPIC_TILES / 2;
            }
        };
    }

    /** A square picture in VRAM bank 0 from $9000 (the enemy's in battle, the credits' Pokémon), collapsing. */
    private static final class Picture {
        final int side;
        final boolean columns; // its tiles go down the columns, else along the rows
        byte[] clean, drawn; // as the game loaded it, and as last drawn here

        Picture(int side, boolean columns) {
            this.side = side;
            this.columns = columns;
        }

        void forget() {
            clean = drawn = null;
        }

        void draw(Bus bus, int tick) {
            int vbk = bus.getByte(0xFF4F) & 1;
            bus.setByte(0xFF4F, 0);
            byte[] current = new byte[side * side * 16];
            for (int i = 0; i < current.length; i++) current[i] = (byte) bus.getByte(FRONTPIC_VRAM + i);
            // The game loads a picture a few tiles a frame: each tile not drawn here is a new clean one.
            if (clean == null) clean = current.clone();
            else for (int t = 0; t < current.length; t += 16) {
                if (!Arrays.equals(current, t, t + 16, drawn, t, t + 16)) System.arraycopy(current, t, clean, t, 16);
            }
            drawn = glitchTiles(clean, side, columns, tick);
            for (int i = 0; i < current.length; i++) {
                if (drawn[i] != current[i]) bus.setByte(FRONTPIC_VRAM + i, drawn[i] & 0xFF);
            }
            bus.setByte(0xFF4F, vbk);
        }
    }

    /** hVBlank's value (home/vblank.asm's routine) while the credits run. */
    private static final int VBLANK_CREDITS = 5;
    /**
     * The credits scroll line by line from wLYOverrides, so neither rSCX nor hSCX moves them. The game itself writes the
     * lines of the two borders, $1F-$26 and from $67 (Gold/Silver) or $87 (Crystal); these are the text's, between.
     */
    private static final int TEXT_LINE = 0x28, TEXT_LINES = 0x66 - TEXT_LINE;

    /**
     * Frame hook: while live, the credits' text (and nothing outside the credits) twitches sideways 3 frames in 17 and
     * the Pokémon walking along the top (4x4 tiles, the same ones five times) collapses as the battle's do.
     * hVBlank and wLYOverrides per game from pret's .sym files; Crystal's are in WRAM bank 5, which the credits keep in.
     */
    public static Consumer<Bus> creditsGlitch(BooleanSupplier live) {
        return new Consumer<>() {
            int vblank, lines, tick;
            final Picture walker = new Picture(4, false);

            @Override
            public void accept(Bus bus) {
                if (!live.getAsBoolean()) return;
                if (lines == 0) {
                    Boolean crystal = PokecenterDig.crystal(bus);
                    if (crystal == null) return;
                    vblank = crystal ? 0xFF9E : 0xFFA0;
                    lines = crystal ? 0xD100 : 0xC700;
                }
                if (bus.getByte(vblank) != VBLANK_CREDITS || lines >= 0xD000 && bus.wramBank() != 5) {
                    walker.forget();
                    return;
                }
                walker.draw(bus, tick);
                int phase = tick++ % 17;
                if (phase > 3) return;
                int shift = phase == 3 ? 0 : phase == 1 ? 0xFD : 3; // and back
                for (int i = 0; i < TEXT_LINES; i++) bus.setByte(lines + TEXT_LINE + i, shift);
            }
        };
    }

    /**
     * MissingNo.-style glitch on Red's 12 overworld tiles (192 bytes): keeps ~75% of rows intact so Red's silhouette
     * stays clear, while shifting 2 rows per tile and overlaying static bars on edge rows. Eyes turn red when speaking.
     */
    static byte[] glitchOverworldTiles(byte[] cleanGfx, int phase, boolean speaking) {
        byte[] out = cleanGfx.clone();
        int glitchRow = (phase * 3) & 7;
        for (int t = 0; t < 12; t++) {
            int base = t * 16;
            // Subtle 1-2px horizontal shift on one row per tile
            int r1 = (glitchRow + t) & 7;
            out[base + r1 * 2] = (byte) ((out[base + r1 * 2] & 0xFF) << 1 | (out[base + r1 * 2] & 0xFF) >>> 7);
            out[base + r1 * 2 + 1] = (byte) ((out[base + r1 * 2 + 1] & 0xFF) << 1 | (out[base + r1 * 2 + 1] & 0xFF) >>> 7);
            // MissingNo. static bar on an edge row of alternating tiles
            if ((t + phase) % 3 == 0) {
                int r2 = (r1 + 4) & 7;
                int mask = (phase & 1) == 0 ? 0xAA : 0x55;
                out[base + r2 * 2] ^= (byte) mask;
                out[base + r2 * 2 + 1] ^= (byte) (mask ^ 0x33);
            }
        }
        if (speaking) {
            for (int[] e : AaaaPlus.EYES) {
                int lo = e[0] * 16 + e[1] * 2;
                out[lo] &= (byte) ~(0x80 >> e[2]);
            }
        }
        return out;
    }

    /** The battle glitch's cycle in frames (1.5 s): blocks and tears, small tears, then a clean moment. */
    static final int CYCLE = 90;
    private static final int BURST_END = 30, SMALL_END = 62, PIC = PIC_SIDE * 8, CLEAR = -1;

    /** One held colour change per cycle, inside the burst: never a strobe, not even at 4x speed. */
    static boolean flashes(int tick) {
        int c = tick % CYCLE;
        return c >= 4 && c < 16;
    }

    /** The enemy's 7x7 picture (784 bytes, tiles down the columns) collapsing, as it looks on this frame. */
    static byte[] glitchFrontpic(byte[] clean, int tick) {
        return glitchTiles(clean, PIC_SIDE, true, tick);
    }

    private static byte[] glitchTiles(byte[] clean, int side, boolean columns, int tick) {
        if (tick % CYCLE >= SMALL_END) return clean.clone();
        int n = side * 8;
        int[][] px = new int[n][n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int at = row(x, y, side, columns), bit = 7 - x % 8;
                px[y][x] = clean[at] >> bit & 1 | (clean[at + 1] >> bit & 1) << 1;
            }
        }
        px = collapse(px, tick, 0);
        byte[] out = new byte[clean.length];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int at = row(x, y, side, columns), bit = 7 - x % 8;
                out[at] |= (byte) ((px[y][x] & 1) << bit);
                out[at + 1] |= (byte) ((px[y][x] >> 1) << bit);
            }
        }
        return out;
    }

    /** Where the two bytes of a pixel's tile row are. */
    private static int row(int x, int y, int side, boolean columns) {
        return (columns ? x / 8 * side + y / 8 : y / 8 * side + x / 8) * 16 + y % 8 * 2;
    }

    /** The effect on colours 0-3 (or CLEAR, around a picture with no background); empty: what a torn slice leaves behind. */
    private static int[][] collapse(int[][] px, int tick, int empty) {
        int c = tick % CYCLE;
        if (c < BURST_END) return tear(corrupt(px, tick), random(1, tick / 3), 2 + tick / 3 % 3, px.length / 6, px.length / 4, empty);
        Random r = random(2, tick / 5);
        return c < SMALL_END && r.nextInt(3) == 0 ? tear(px, r, 1, 2, 1, empty) : px;
    }

    /** The same for the same effect and step, so a picture holds for a few frames; the seeds spread apart. */
    private static Random random(int effect, int step) {
        return new Random((step * 31L + effect) * 0x9E3779B97F4A7C15L);
    }

    /** Whole slices of the picture, up to maxHeight rows, jumped sideways by up to maxShift pixels. */
    private static int[][] tear(int[][] px, Random r, int slices, int maxHeight, int maxShift, int empty) {
        int[][] out = px.clone();
        int n = px.length;
        for (int i = 0; i < slices; i++) {
            int from = r.nextInt(n), to = Math.min(n, from + 2 + r.nextInt(maxHeight - 1));
            int shift = (maxShift < 4 ? maxShift : 4 + r.nextInt(maxShift - 3)) * (r.nextBoolean() ? 1 : -1);
            for (int y = from; y < to; y++) {
                out[y] = new int[n];
                Arrays.fill(out[y], empty);
                for (int x = Math.max(0, shift); x < Math.min(n, n + shift); x++) out[y][x] = px[y][x - shift];
            }
        }
        return out;
    }

    /** Some of the body's 8x8 blocks as other blocks, their negative, bars or scrambled colours; new ones every 5 frames. */
    private static int[][] corrupt(int[][] px, int tick) {
        int n = px.length, side = n / 8, tiles = side * side;
        int[][] out = new int[n][];
        for (int y = 0; y < n; y++) out[y] = px[y].clone();
        List<int[]> body = new ArrayList<>();
        for (int t = 0; t < tiles; t++) {
            int drawn = 0;
            for (int i = 0; i < 64; i++) if (px[t / side * 8 + i / 8][t % side * 8 + i % 8] > 0) drawn++;
            if (drawn > 14) body.add(new int[] {t % side * 8, t / side * 8});
        }
        if (body.isEmpty()) return out;
        Random r = random(3, tick / 5);
        List<int[]> hit = new ArrayList<>(body);
        Collections.shuffle(hit, r);
        for (int[] to : hit.subList(0, Math.min(hit.size(), Math.max(2, tiles / 12) + r.nextInt(tiles / 5)))) {
            int kind = r.nextInt(4), row = r.nextInt(8);
            int[] from = body.get(r.nextInt(body.size()));
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int own = px[to[1] + y][to[0] + x];
                    out[to[1] + y][to[0] + x] = switch (kind) {
                        case 0 -> px[from[1] + y][from[0] + x];
                        case 1 -> 3 - Math.max(own, 0);
                        case 2 -> x % 2 == 0 ? 3 : px[to[1] + row][to[0] + x];
                        default -> own == CLEAR && (x * y & 3) == 0 ? CLEAR : Math.max(own, 0) ^ (x * y & 3);
                    };
                }
            }
        }
        return out;
    }

    /** The Hall of Fame strip: two cycles, a picture every 3 frames of the game (50 ms). The browser steps through it. */
    static final int STRIP_STEP = 3, STRIP_FRAMES = 2 * CYCLE / STRIP_STEP;

    /**
     * A 56x56 trainer picture as AAAA++ shows in battle, all of it: a strip of STRIP_FRAMES pictures side by side
     * (transparent around him). The same bytes when unreadable or another size.
     */
    public static byte[] glitched(byte[] png) {
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
            if (src == null || src.getWidth() != PIC || src.getHeight() != PIC) return png;
            // The picture's own colours, lightest first: colours 0-3 of the game.
            int[] argb = src.getRGB(0, 0, PIC, PIC, null, 0, PIC);
            List<Integer> colours = new ArrayList<>(Arrays.stream(argb).filter(c -> c >>> 24 != 0).distinct().boxed()
                    .sorted(Comparator.comparingInt(c -> -((c >> 16 & 0xFF) + (c >> 8 & 0xFF) + (c & 0xFF)))).toList());
            if (colours.size() != 4) return png;
            int[][] px = new int[PIC][PIC];
            for (int i = 0; i < argb.length; i++) px[i / PIC][i % PIC] = argb[i] >>> 24 == 0 ? CLEAR : colours.indexOf(argb[i]);

            BufferedImage out = new BufferedImage(PIC * STRIP_FRAMES, PIC, BufferedImage.TYPE_INT_ARGB);
            for (int f = 0; f < STRIP_FRAMES; f++) {
                int tick = f * STRIP_STEP;
                int[][] shown = collapse(px, tick, CLEAR);
                for (int y = 0; y < PIC; y++) {
                    for (int x = 0; x < PIC; x++) {
                        int c = shown[y][x];
                        if (c == CLEAR) continue;
                        int flash = c == 1 ? FLASH_MAGENTA : FLASH_CYAN;
                        out.setRGB(f * PIC + x, y, flashes(tick) && (c == 1 || c == 2)
                                ? 0xFF000000 | Gen2Pic.rgb555(flash & 31, flash >> 5 & 31, flash >> 10) : colours.get(c));
                    }
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            return png;
        }
    }
}

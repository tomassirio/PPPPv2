package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * AAAA++: unlocked once a player has beaten AAAA+ all 11 times (claimed every AAAA+ reward). Mt. Silver's Red returns
 * as AAAA++ with all six Pokémon at Lv 121 (0x79), maxed DVs (15/15/15/15), held items and anti-setup movesets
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

    /** Enemy frontpic in VRAM bank 0 (vTilesFrontpic: 7x7 = 49 tiles = 784 bytes). */
    private static final int FRONTPIC_VRAM = 0x8000, FRONTPIC_TILES = 49, FRONTPIC_BYTES = FRONTPIC_TILES * 16;

    /**
     * Red as AAAA++: TrainerClassDVs' RED entry maxed to 15/15/15/15 (0xFF, 0xFF), his TrainerPalettes entry glitched,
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
        return out;
    }

    /** RGB555 channel-rotated & XOR'd MissingNo.-style glitch color. */
    static int glitchColor(int rgb555) {
        int r = rgb555 & 0x1F, g = rgb555 >> 5 & 0x1F, b = rgb555 >> 10 & 0x1F;
        return ((b ^ 0x1A) | ((r ^ 0x0D) << 5) | ((g ^ 0x15) << 10)) & 0x7FFF;
    }

    /**
     * The glitched credits that roll after a win over AAAA++: CreditsPalettes corrupted with MissingNo.-style glitch
     * colours and the credits name replaced with a glitched string.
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
     *    sprite) in VRAM bank 0 (0x8000..0x8310) and applies a recognizable MissingNo.-style tile glitch.
     */
    public static Consumer<Bus> hook(BooleanSupplier on, byte[] gfx, Runnable seen) {
        return new Consumer<>() {
            AaaaPlus.Layout at;
            boolean known, told;
            int vram = -1, vramBank;
            int tick;
            byte[] cleanPic, lastGlitchedPic;
            int lastPicPhase = -1;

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
                cleanPic = null;
                lastGlitchedPic = null;
                lastPicPhase = -1;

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
                int vbk = bus.getByte(0xFF4F) & 1;
                if (vram < 0) findOverworld(bus);
                if (vram >= 0 && (tick % 8 == 0 || speaking)) {
                    byte[] glitched = glitchOverworldTiles(gfx, (tick / 8) & 7, speaking);
                    bus.setByte(0xFF4F, vramBank);
                    for (int i = 0; i < glitched.length; i++) {
                        bus.setByte(vram + i, glitched[i] & 0xFF);
                    }
                    bus.setByte(0xFF4F, vbk);
                }
            }

            private void findOverworld(Bus bus) {
                int vbk = bus.getByte(0xFF4F) & 1;
                vram = -1;
                for (int bank = 0; bank < 2 && vram < 0; bank++) {
                    bus.setByte(0xFF4F, bank);
                    for (int a = 0x8000; a <= 0x9000 - 12 * 16; a += 16) {
                        boolean ok = true;
                        for (int t : new int[] {0, 1, 2, 3, 8}) {
                            for (int i = 0; i < 16 && ok; i++) {
                                ok = bus.getByte(a + t * 16 + i) == (gfx[t * 16 + i] & 0xFF);
                            }
                        }
                        if (ok) {
                            vram = a;
                            vramBank = bank;
                            break;
                        }
                    }
                }
                bus.setByte(0xFF4F, vbk);
            }

            private void glitchBattleFrontpic(Bus bus) {
                int vbk = bus.getByte(0xFF4F) & 1;
                bus.setByte(0xFF4F, 0);
                byte[] current = new byte[FRONTPIC_BYTES];
                boolean nonZero = false;
                for (int i = 0; i < FRONTPIC_BYTES; i++) {
                    int b = bus.getByte(FRONTPIC_VRAM + i) & 0xFF;
                    current[i] = (byte) b;
                    if (b != 0) nonZero = true;
                }
                if (!nonZero) {
                    bus.setByte(0xFF4F, vbk);
                    return;
                }
                // Detect when the game loaded a new trainer or Pokémon frontpic into VRAM.
                if (cleanPic == null || (lastGlitchedPic != null && !Arrays.equals(current, lastGlitchedPic))) {
                    cleanPic = current;
                    lastPicPhase = -1;
                }
                int phase = (tick / 8) & 7;
                if (phase != lastPicPhase) {
                    lastGlitchedPic = glitchFrontpicTiles(cleanPic, phase);
                    for (int i = 0; i < FRONTPIC_BYTES; i++) {
                        bus.setByte(FRONTPIC_VRAM + i, lastGlitchedPic[i] & 0xFF);
                    }
                    lastPicPhase = phase;
                }
                bus.setByte(0xFF4F, vbk);
            }
        };
    }

    /**
     * Live credits glitch hook: while the AAAA++ credits are rolling (live == true and outside battle), subtly jitters
     * the horizontal scroll register (hSCX) on a periodic pulse so the credits roll visibly glitches.
     */
    public static Consumer<Bus> creditsGlitch(BooleanSupplier live) {
        return new Consumer<>() {
            AaaaPlus.Layout at;
            boolean known;
            int tick;

            @Override
            public void accept(Bus bus) {
                if (!live.getAsBoolean()) return;
                if (!known) {
                    known = true;
                    Boolean crystal = PokecenterDig.crystal(bus);
                    at = crystal == null ? null : crystal ? AaaaPlus.CRYSTAL : AaaaPlus.GOLD_SILVER;
                }
                if (at == null || bus.wramBank() != 1) return;
                if ((bus.getByte(at.battleMode()) & 0xFF) != 0) return;
                tick++;
                if (tick % 17 < 3) {
                    int scx = bus.getByte(0xFF43) & 0xFF;
                    bus.setByte(0xFF43, (scx + ((tick & 1) == 0 ? 3 : -3)) & 0xFF);
                }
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

    /**
     * MissingNo.-style glitch on a 7x7 Gen 2 battle frontpic (784 bytes, column-major): leaves the core silhouette
     * recognizable while adding classic MissingNo. vertical static bars on one edge column and horizontal scanline
     * tears across 2 rows that subtly crawl with phase.
     */
    static byte[] glitchFrontpicTiles(byte[] clean, int phase) {
        byte[] out = clean.clone();
        int staticCol = phase % 2 == 0 ? 0 : 6;
        int tearRowA = (phase + 1) % 7;
        int tearRowB = (phase + 4) % 7;
        for (int col = 0; col < 7; col++) {
            for (int row = 0; row < 7; row++) {
                int tile = col * 7 + row;
                int base = tile * 16;
                if (col == staticCol && (row + phase) % 2 == 0) {
                    // MissingNo. vertical bar static on alternating edge-column tiles
                    for (int y = 0; y < 8; y++) {
                        int pat = ((y + phase) & 1) == 0 ? 0xCC : 0x33;
                        out[base + y * 2] ^= (byte) pat;
                        out[base + y * 2 + 1] ^= (byte) (pat ^ 0xAA);
                    }
                } else if (row == tearRowA || row == tearRowB) {
                    // Horizontal scanline tear on 2 rows of the tile (keeps the rest of the sprite intact)
                    int yStart = row == tearRowA ? 2 : 5;
                    for (int y = yStart; y < yStart + 2; y++) {
                        int shift = row == tearRowA ? 2 : 6;
                        int lo = out[base + y * 2] & 0xFF, hi = out[base + y * 2 + 1] & 0xFF;
                        out[base + y * 2] = (byte) ((lo << shift | lo >>> (8 - shift)) & 0xFF);
                        out[base + y * 2 + 1] = (byte) ((hi << shift | hi >>> (8 - shift)) & 0xFF);
                    }
                }
            }
        }
        return out;
    }

    /**
     * Hall of Fame trainer picture for AAAA++: MissingNo.-style glitched Red PNG (inverted mid-colors with cyan/magenta
     * chromatic split, horizontal slice shifts, and static pixel blocks along the edge, while remaining recognizable).
     */
    public static byte[] glitched(byte[] png) {
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
            if (src == null) return png;
            int w = src.getWidth(), h = src.getHeight();
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                // Horizontal slice shift on 4 bands
                int shift = (y >= h / 6 && y < h / 6 + 3) ? 3
                        : (y >= h * 2 / 5 && y < h * 2 / 5 + 2) ? -3
                        : (y >= h * 3 / 5 && y < h * 3 / 5 + 3) ? 2
                        : (y >= h * 4 / 5 && y < h * 4 / 5 + 2) ? -2 : 0;
                for (int x = 0; x < w; x++) {
                    int sx = Math.floorMod(x - shift, w);
                    int argb = src.getRGB(sx, y);
                    int a = argb >>> 24, rgb = argb & 0xFFFFFF;
                    if (a == 0) {
                        out.setRGB(x, y, 0);
                        continue;
                    }
                    // Chromatic split on left/right neighbors for non-white/non-black pixels
                    int left = src.getRGB(Math.floorMod(sx - 2, w), y) & 0xFFFFFF;
                    int right = src.getRGB(Math.floorMod(sx + 2, w), y) & 0xFFFFFF;
                    if (rgb != 0xFFFFFF && rgb != 0) {
                        int r = (~left >> 16) & 0xFF;
                        int g = (~rgb >> 8) & 0xFF;
                        int b = (~right) & 0xFF;
                        rgb = r << 16 | g << 8 | b;
                    }
                    // MissingNo. static blocks along the right edge
                    if (x >= w - 7 && ((x / 2 + y / 2) % 3 == 0) && (y % 5 != 0)) {
                        rgb = ((x + y) & 1) == 0 ? 0xFF2050 : 0x10F0E0;
                    }
                    out.setRGB(x, y, a << 24 | rgb);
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

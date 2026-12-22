package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * AAAA+: PPPPv2's last patch. For a player who already beat AAAA on Mt. Silver (V1Red), he comes back with the AAAA+
 * team (V1Red.PLUS_RECORD, all shiny), his colours inverted, "The pibgrimage is not over..." in place of his dots, his eyes
 * going red while he says it, and he stays on the summit after a win. Each win pays out the next of REWARDS.
 * Gold, Silver and Crystal; every address from pret's pokecrystal11.sym / pokegold.sym (2026-12-21), checked against
 * the ROMs in data/ by AaaaPlusTest.
 */
public final class AaaaPlus {
    private AaaaPlus() {}

    /**
     * The first form of every line no Pib had caught on 2026-12-21 (prod's pibs:dex:caught, 232 of 251), in Pokédex
     * order: a player's nth AAAA+ win pays out the nth, at Lv 10 with the level-up moves it knows by then (pret
     * data/pokemon/evos_attacks.asm). Random DVs: Gen 2's own 1 in 8192 shiny.
     */
    public static final List<String> REWARDS = List.of("Bulbasaur", "Charmander", "Squirtle", "Omanyte", "Kabuto",
            "Articuno", "Zapdos", "Moltres", "Mewtwo", "Mew", "Celebi");
    private static final Map<String, List<String>> MOVES = Map.ofEntries(
            Map.entry("Bulbasaur", List.of("Tackle", "Growl", "Leech Seed", "Vine Whip")),
            Map.entry("Charmander", List.of("Scratch", "Growl", "Ember")),
            Map.entry("Squirtle", List.of("Tackle", "Tail Whip", "Bubble", "Withdraw")),
            Map.entry("Omanyte", List.of("Constrict", "Withdraw")),
            Map.entry("Kabuto", List.of("Scratch", "Harden", "Absorb")),
            Map.entry("Articuno", List.of("Gust", "Powder Snow")),
            Map.entry("Zapdos", List.of("Peck", "ThunderShock")),
            Map.entry("Moltres", List.of("Wing Attack", "Ember")),
            Map.entry("Mewtwo", List.of("Confusion", "Disable")),
            Map.entry("Mew", List.of("Pound", "Transform")),
            Map.entry("Celebi", List.of("Leech Seed", "Confusion", "Heal Bell", "Safeguard")));
    /** REWARDS' Pokédex numbers (their pictures in the browser). */
    public static final List<Integer> DEX = List.of(1, 4, 7, 138, 140, 144, 145, 146, 150, 151, 251);
    public static final int LEVEL = 10;
    /** Gift ids in the Mystery Gift queue: "aaaa-plus-{n}", n from 1. */
    public static final String GIFT = "aaaa-plus-";

    /** The reward for a player's nth AAAA+ win (from 1), or null past the list. */
    public static String reward(int n) {
        return n >= 1 && n <= REWARDS.size() ? REWARDS.get(n - 1) : null;
    }

    /** The Pokémon a gift id names (MysteryGifts), or null when it is not an AAAA+ one. */
    static GiftMon.Spec spec(String giftId) {
        if (!giftId.startsWith(GIFT)) return null;
        String species;
        try {
            species = reward(Integer.parseInt(giftId.substring(GIFT.length())));
        } catch (NumberFormatException e) {
            return null;
        }
        return species == null ? null : new GiftMon.Spec(species, LEVEL, MOVES.get(species), false, false);
    }

    /** Addresses per game. Script offsets: Red (maps/SilverCaveRoom3.asm), events: SilverCaveRoom3_MapEvents. */
    record Layout(int dvs, int palettes, int script, int events, int disappear, int pause, int mapGroup, int map,
                  int scriptRunning, int battleMode, int obPals1, int obPals2, int palBank) {}

    static final Layout CRYSTAL = new Layout(rom(0x09, 0x70D6), rom(0x02, 0x70CE), rom(0x63, 0x4603), rom(0x63, 0x4644),
            0x6E, 0x8B, 0xDCB5, 76, 0xD438, 0xD22D, 0xD040, 0xD0C0, 5);
    static final Layout GOLD_SILVER = new Layout(rom(0x09, 0x7283), rom(0x02, 0x753D), rom(0x47, 0x425E), rom(0x47, 0x429F),
            0x6D, 0x8A, 0xDA00, 68, 0xD15F, 0xD116, 0xC240, 0xC2C0, 0);

    /** pret constants/trainer_constants.asm RED; SILVER_CAVE_ROOM_3 is in map group 3 in all three games. */
    private static final int RED = 0x3F, GROUP = 3;
    /** pret constants/event_flags.asm, the same in all three: set, Red's object is hidden. */
    private static final int RED_IN_MT_SILVER = 1890;
    /** PAL_NPC_ROCK (constants/sprite_data_constants.asm): a palette nothing in Silver Cave Room 3 uses. */
    static final int SLOT = 7;
    /** Red's object: object_event's palette << 4 | type byte, 18 bytes into the events; PAL_NPC_RED. */
    private static final int OBJECT_PALETTE = 0x12, PAL_NPC_RED = 0x80;
    /** Byte offsets in the Red script: writetext RedSeenText's operand, disappear SILVERCAVEROOM3_RED. */
    private static final int SEEN_TEXT = 6, DISAPPEAR = 0x24;
    /** "The pibgrimage" / "is not over......" in a zero tail of the script's bank. */
    static final byte[] SEEN = PokecenterDig.text("The pibgrimage", 0x4F, "is not over......", 0x57);

    private static int rom(int bank, int address) {
        return bank * 0x4000 + address - 0x4000;
    }

    static Layout layout(byte[] rom) {
        Boolean crystal = PokemonGen2.crystal(rom);
        return crystal == null ? null : crystal ? CRYSTAL : GOLD_SILVER;
    }

    /**
     * Red as AAAA+: TrainerClassDVs' RED entry Atk 15 / Def 10 / Spd 10 / Spc 10 (every one of his shiny), his
     * TrainerPalettes entry inverted, his seen text, `disappear` as `pause 1` (he stays), his object on PAL_NPC_ROCK
     * (the hook inverts that one; he shared PAL_NPC_RED with Chris). The same array when anything is not where
     * expected.
     */
    public static byte[] patch(byte[] rom) {
        Layout at = layout(rom);
        if (at == null) return rom;
        int dvs = at.dvs() + (RED - 1) * 2, pal = at.palettes() + RED * 4, s = at.script(), ev = at.events() + OBJECT_PALETTE;
        if ((rom[dvs] & 0xFF) != 0xFD || (rom[dvs + 1] & 0xFF) != 0xDE) return rom;
        if ((rom[s + SEEN_TEXT - 1] & 0xFF) != 0x4C || (rom[s + DISAPPEAR] & 0xFF) != at.disappear()) return rom;
        if ((rom[ev] & 0xFF) != PAL_NPC_RED) return rom;
        int bank = s / 0x4000 * 0x4000, text = bank + 0x4000 - 0x40;
        for (int i = text; i < bank + 0x4000; i++) if (rom[i] != 0) return rom;

        byte[] out = rom.clone();
        out[dvs] = (byte) 0xFA;
        out[dvs + 1] = (byte) 0xAA;
        for (int i = 0; i < 4; i += 2) {
            int c = (out[pal + i] & 0xFF | (out[pal + i + 1] & 0xFF) << 8) ^ 0x7FFF;
            out[pal + i] = (byte) c;
            out[pal + i + 1] = (byte) (c >> 8);
        }
        System.arraycopy(SEEN, 0, out, text, SEEN.length);
        out[s + SEEN_TEXT] = (byte) (0x4000 + text % 0x4000);
        out[s + SEEN_TEXT + 1] = (byte) ((0x4000 + text % 0x4000) >> 8);
        out[s + DISAPPEAR] = (byte) at.pause();
        out[s + DISAPPEAR + 1] = 1;
        out[ev] = (byte) (0x80 | SLOT << 4);
        plusGlyph(out);
        return out;
    }

    /**
     * What a first win over AAAA changes in the running ROM (diff of rom and its patch): all but the script's
     * `disappear`, which runs right after the battle and sets the flag that win is read from.
     */
    public static Map<Integer, Integer> firstWin(byte[] rom, byte[] patched) {
        Layout at = layout(rom);
        if (at == null) return diff(rom, patched);
        byte[] out = patched.clone();
        System.arraycopy(rom, at.script() + DISAPPEAR, out, at.script() + DISAPPEAR, 2);
        return diff(rom, out);
    }

    /** pret charmap's Ö ($C1, only in European mail): drawn as "+" by plusGlyph, for the name AAAA+. */
    public static final int PLUS_CHAR = 0xC1;
    /** 1bpp rows (gfx/font/font.png) of A, Ä (to find each copy of the font), Ö and the + drawn over it. */
    private static final byte[] FONT_A = bytes(0x10, 0x28, 0x28, 0x44, 0x7C, 0x82, 0x82, 0x00),
            FONT_UMLAUT_A = bytes(0x28, 0x10, 0x28, 0x44, 0x7C, 0x82, 0x82, 0x00),
            FONT_ACUTE_A = bytes(0x08, 0x10, 0x28, 0x44, 0x7C, 0x82, 0x82, 0x00),
            FONT_UMLAUT_O = bytes(0x28, 0x38, 0x44, 0x82, 0x82, 0x44, 0x38, 0x00),
            FONT_PLUS = bytes(0x00, 0x10, 0x10, 0x7C, 0x10, 0x10, 0x00, 0x00);

    /** Ö as + in every copy of the font (A at tile $80, Ä at $C0, Ö at $C1: 4 in Crystal, 1 in Gold and Silver). */
    static void plusGlyph(byte[] rom) {
        int umlautA = (0xC0 - 0x80) * 8, o = (PLUS_CHAR - 0x80) * 8;
        for (int at = PokecenterDig.indexOf(rom, FONT_A, 0); at >= 0; at = PokecenterDig.indexOf(rom, FONT_A, at + 1)) {
            if (at + o + 8 > rom.length) break;
            // Ä, or the Á Credits draws over it first (the font found by its A, Ä/Á, Ö)
            if ((Arrays.equals(rom, at + umlautA, at + umlautA + 8, FONT_UMLAUT_A, 0, 8)
                    || Arrays.equals(rom, at + umlautA, at + umlautA + 8, FONT_ACUTE_A, 0, 8))
                    && Arrays.equals(rom, at + o, at + o + 8, FONT_UMLAUT_O, 0, 8)) {
                System.arraycopy(FONT_PLUS, 0, rom, at + o, 8);
            }
        }
    }

    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    /** The bytes patch changes: ROM offset -> new value (EmulatorHost.patchRom), from the ROM before and after. */
    /** Who the credits name after a win over AAAA+, in place of pppp.rom.credits. */
    public static final String CREDITS_NAME = "OIRIS SAMOT";
    /**
     * CreditsPalettes (gfx/credits/credits.pal), found by the first scene's first colours: Crystal's 4 scenes of 3
     * palettes, Gold and Silver's 4 scenes of 1.
     */
    private static final int[][][] CREDITS_PAL_START = {{{31, 0, 31}, {31, 25, 0}, {11, 14, 31}, {7, 7, 7}},
            {{31, 31, 31}, {29, 8, 27}, {15, 24, 12}, {7, 7, 7}}};
    private static final int[] CREDITS_PALS = {4 * 3 * 4 * 2, 4 * 4 * 2};

    /**
     * The credits that roll after a win over AAAA+: CreditsPalettes inverted (each colour ^ 0x7FFF) and the name
     * Credits wrote ({@code named}, pppp.rom.credits) turned into {@link #CREDITS_NAME}. Either is left alone when it is
     * not found (another build, credits feature off).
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
                int v = (out[i] & 0xFF | (out[i + 1] & 0xFF) << 8) ^ 0x7FFF;
                out[i] = (byte) v;
                out[i + 1] = (byte) (v >> 8);
            }
            break;
        }
        String was = named == null ? null : Credits.line(named), now = Credits.line(CREDITS_NAME);
        int at = was == null ? -1 : indexOf(out, Credits.encode(was));
        if (at >= 0 && now != null) {
            byte[] name = Credits.encode(now);
            if (name.length <= was.length()) System.arraycopy(name, 0, out, at, name.length);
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

    public static Map<Integer, Integer> diff(byte[] before, byte[] after) {
        Map<Integer, Integer> out = new java.util.HashMap<>();
        if (before.length != after.length) return out;
        for (int i = 0; i < before.length; i++) if (before[i] != after[i]) out.put(i, after[i] & 0xFF);
        return out;
    }

    /**
     * Red's eyes in RedSpriteGFX (gfx/sprites/red.png): {tile, row, column} of each pixel, colour 3 in the ROM. Tiles
     * 0-3 face down (TL, TR, BL, BR), 8-11 sideways (right is the same tiles flipped); facing up shows none.
     */
    static final int[][] EYES = {{0, 7, 6}, {1, 7, 1}, {2, 0, 6}, {3, 0, 1}, {8, 6, 5}, {8, 7, 5}};
    /** RedSpriteGFX's first tile (30:46C0 in all three), to find his tiles in VRAM. */
    static final int GFX = rom(0x30, 0x46C0);
    /** Pure red, RGB555. */
    static final int RED_COLOUR = 0x001F;

    /**
     * Frame hook (one per console; does nothing until on is true): in Silver Cave Room 3, object palette SLOT is the
     * inverse of palette 0 (PAL_NPC_RED, his own colours), in wOBPals1/wOBPals2 and the hardware. While a script runs
     * outside battle (he speaks, the challenge, the credits' lead-in) his eye pixels in VRAM take colour 2 and that
     * colour is pure red; when it ends the pixels go back. gfx: the ROM's 12 tiles of RedSpriteGFX (192 bytes).
     */
    /** Runs off once the next battle starts while live says the AAAA+ credits are in: they are for that win only. */
    public static Consumer<Bus> untilNextBattle(BooleanSupplier live, Runnable off) {
        return new Consumer<>() {
            Layout at;
            boolean known;

            @Override
            public void accept(Bus bus) {
                if (!live.getAsBoolean()) return;
                if (!known) {
                    known = true;
                    Boolean crystal = PokecenterDig.crystal(bus);
                    at = crystal == null ? null : crystal ? CRYSTAL : GOLD_SILVER;
                }
                if (at != null && bus.wramBank() == 1 && (bus.getByte(at.battleMode()) & 0xFF) != 0) off.run();
            }
        };
    }

    public static Consumer<Bus> hook(BooleanSupplier on, byte[] gfx) {
        return hook(on, gfx, () -> {});
    }

    /** As {@link #hook(BooleanSupplier, byte[])}; seen runs once, the first frame the player is in his room. */
    public static Consumer<Bus> hook(BooleanSupplier on, byte[] gfx, Runnable seen) {
        return new Consumer<>() {
            Layout at;
            boolean known, told;
            int vram = -1, vramBank; // where his tile 0 is, -1 unknown
            boolean red;

            @Override
            public void accept(Bus bus) {
                if (!on.getAsBoolean()) return;
                if (!known) {
                    known = true;
                    Boolean crystal = PokecenterDig.crystal(bus);
                    at = crystal == null ? null : crystal ? CRYSTAL : GOLD_SILVER;
                }
                if (at == null || bus.wramBank() != 1) return;
                if (bus.getByte(at.mapGroup()) == GROUP && bus.getByte(at.mapGroup() + 1) == at.map() - 1) unhide(bus);
                if (bus.getByte(at.mapGroup()) != GROUP || bus.getByte(at.mapGroup() + 1) != at.map()) {
                    vram = -1;
                    red = false;
                    return;
                }
                if (!told) {
                    told = true;
                    seen.run();
                }
                boolean speaking = bus.getByte(at.battleMode()) == 0 && bus.getByte(at.scriptRunning()) != 0;
                if (bus.getByte(at.battleMode()) != 0) return; // the battle has its own palettes
                palettes(bus, speaking);
                eyes(bus, speaking);
            }

            /**
             * The game hides Red once beaten, until the next Hall of Fame; AAAA+ is back as soon as they climb again.
             * Done in Room 2, on the way up, not at once: the flag is also how the win is read (Gen2Save.redBeaten).
             */
            private void unhide(Bus bus) {
                int flag = (at == CRYSTAL ? 0xDA72 : 0xD7B7) + RED_IN_MT_SILVER / 8; // wEventFlags (pokecrystal11.sym, pokegold.sym)
                bus.setByte(flag, bus.getByte(flag) & ~(1 << RED_IN_MT_SILVER % 8));
            }

            private void palettes(Bus bus, boolean speaking) {
                int svbk = bus.getByte(0xFF70);
                if (at.palBank() != 0) bus.setByte(0xFF70, at.palBank());
                int[] hw = null;
                for (int buffer : new int[] {at.obPals1(), at.obPals2()}) {
                    int[] colours = new int[4];
                    for (int c = 0; c < 4; c++) {
                        int v = bus.getByte(buffer + c * 2) | bus.getByte(buffer + c * 2 + 1) << 8;
                        colours[c] = c == 0 ? v : v ^ 0x7FFF;
                    }
                    if (speaking) colours[2] = RED_COLOUR;
                    for (int c = 0; c < 4; c++) {
                        bus.setByte(buffer + SLOT * 8 + c * 2, colours[c] & 0xFF);
                        bus.setByte(buffer + SLOT * 8 + c * 2 + 1, colours[c] >> 8);
                    }
                    hw = colours;
                }
                if (at.palBank() != 0) bus.setByte(0xFF70, svbk);
                bus.setByte(0xFF6A, 0x80 | SLOT * 8); // OCPS, auto-increment
                for (int c = 0; c < 4; c++) {
                    bus.setByte(0xFF6B, hw[c] & 0xFF);
                    bus.setByte(0xFF6B, hw[c] >> 8);
                }
            }

            private void eyes(Bus bus, boolean speaking) {
                if (speaking == red) return;
                int vbk = bus.getByte(0xFF4F) & 1;
                if (vram < 0 || !matches(bus, vram, vramBank, red)) find(bus);
                if (vram >= 0) {
                    bus.setByte(0xFF4F, vramBank);
                    for (int[] e : EYES) {
                        int lo = vram + e[0] * 16 + e[1] * 2, bit = 0x80 >> e[2], b = bus.getByte(lo);
                        bus.setByte(lo, speaking ? b & ~bit : b | bit); // colour 3 <-> 2: only the low bit
                    }
                    bus.setByte(0xFF4F, vbk);
                }
                red = speaking;
            }

            /** His tiles 0-3 and 8 at address in VRAM bank, as the ROM has them (eyes red or not). */
            private boolean matches(Bus bus, int address, int bank, boolean eyesRed) {
                int vbk = bus.getByte(0xFF4F) & 1;
                bus.setByte(0xFF4F, bank);
                byte[] want = gfx.clone();
                if (eyesRed) for (int[] e : EYES) want[e[0] * 16 + e[1] * 2] &= (byte) ~(0x80 >> e[2]);
                boolean ok = true;
                for (int t : new int[] {0, 1, 2, 3, 8}) {
                    for (int i = 0; i < 16 && ok; i++) ok = bus.getByte(address + t * 16 + i) == (want[t * 16 + i] & 0xFF);
                }
                bus.setByte(0xFF4F, vbk);
                return ok;
            }

            private void find(Bus bus) {
                vram = -1;
                for (int bank = 0; bank < 2 && vram < 0; bank++) {
                    for (int a = 0x8000; a <= 0x9000 - 12 * 16; a += 16) {
                        if (matches(bus, a, bank, red)) {
                            vram = a;
                            vramBank = bank;
                            break;
                        }
                    }
                }
            }
        };
    }

    /**
     * A trainer picture (PNG) as AAAA+ shows in battle: its two middle colours inverted, white and black kept (the
     * patch inverts only his TrainerPalettes entry; the game adds white and black). The same bytes if unreadable.
     */
    public static byte[] inverted(byte[] png) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            if (img == null) return png;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int argb = img.getRGB(x, y), rgb = argb & 0xFFFFFF;
                    if (rgb != 0xFFFFFF && rgb != 0) img.setRGB(x, y, argb & 0xFF000000 | ~rgb & 0xFFFFFF);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            return png;
        }
    }

    /** RedSpriteGFX's 12 tiles from the ROM (the hook's gfx), or null for other ROMs. */
    public static byte[] gfx(byte[] rom) {
        if (layout(rom) == null || rom.length < GFX + 192) return null;
        return java.util.Arrays.copyOfRange(rom, GFX, GFX + 192);
    }
}

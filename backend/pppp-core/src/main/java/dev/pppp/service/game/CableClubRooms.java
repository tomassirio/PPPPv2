package dev.pppp.service.game;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Crystal's Trade Center dressed as its unused Mobile Trade Room, and the Colosseum as the Battle Tower's battle room,
 * each keeping the Cable Club's two chairs and table (their steps, collision included, copied from the room's own
 * tileset). Each room gets a tileset of its own in a slot no map uses (0 and 32): a copy of the borrowed map's tileset
 * with the furniture tiles put into tile ids its blocks leave free, its blocks (metatiles, collision) plus the new
 * ones, and its PalMap; as no LoadSpecialMapPalette case knows those ids, the rooms take the indoor colours (yellow
 * floor, green frame) rather than the Pokécom Center's grey. The Battle Tower room is a block narrower: the Colosseum's
 * warps, bg events (the table) and objects (the friends on the chairs) move a step left.
 * Formats (pret pokecrystal): map_header (bank, tileset, environment, attributes), map_attributes (border, height,
 * width, blocks bank + pointer, scripts bank, ...), events (2 filler, warps 5 bytes, coord events 8, bg events 5,
 * objects 13), tileset (gfx bank + pointer, meta, collision, anim, 2 unused, PalMap in bank $13). Gold and Silver have
 * neither room: they are left alone.
 */
public final class CableClubRooms {
    private static final int BANK = 0x4000, MAP_GROUPS = rom(0x25, 0x4000), TILESETS = rom(0x13, 0x5596), TILESET_ENTRY = 15,
            HEADER = 9, PALMAP_BANK = 0x13, BLOCKS = 64, PALMAP = 0x70, TILES = 192, TILE = 16, LZ_LONG_LITERAL = 0xE0,
            LZ_END = 0xFF, DATA_BANK = 0x76;

    /** A link room, the map whose look it takes, the tileset slot it gets, and how far (steps) its events move. */
    private record Room(String map, String look, int tileset, int shift, boolean carpet) {}

    private static final List<Room> ROOMS = List.of(new Room("TRADE_CENTER", "MOBILE_TRADE_ROOM", 0, 0, true),
            new Room("COLOSSEUM", "BATTLE_TOWER_BATTLE_ROOM", 32, -1, false));

    /** The chairs and the table: steps 3-6 of row 4 in the Cable Club rooms. */
    private static final int FURNITURE_X = 3, FURNITURE_Y = 4, FURNITURE_W = 4;

    private CableClubRooms() {}

    /** The ROM with both rooms redone; untouched for Gold, Silver or bytes that are not where they should be. */
    public static byte[] patch(byte[] rom) {
        if (!Gen2MapArt.fits(rom)) return rom;
        byte[] out = rom.clone();
        String[][] ids = PokemonGen2.mapConstants(true);
        for (Room r : ROOMS) {
            if (!room(out, ids, r)) return rom;
        }
        return out;
    }

    /** The seats of a link room after the patch, by game: x of the chair map object 1 sits on, and of object 2. */
    public static int[] chairs(boolean crystal, String map) {
        return crystal && "COLOSSEUM".equals(map) ? new int[] {2, 5} : new int[] {3, 6};
    }

    private static boolean room(byte[] rom, String[][] ids, Room r) {
        int link = header(rom, ids, r.map), look = header(rom, ids, r.look);
        if (link < 0 || look < 0) return false;
        int linkAttr = rom(rom[link] & 0xFF, u16(rom, link + 3)), lookAttr = rom(rom[look] & 0xFF, u16(rom, look + 3));
        int linkW = rom[linkAttr + 2] & 0xFF, linkH = rom[linkAttr + 1] & 0xFF, w = rom[lookAttr + 2] & 0xFF, h = rom[lookAttr + 1] & 0xFF;
        if (linkW != 5 || linkH != 4 || h != 4 || w != linkW + r.shift) return false;
        int linkSet = TILESETS + (rom[link + 1] & 0xFF) * TILESET_ENTRY, lookSet = TILESETS + (rom[look + 1] & 0xFF) * TILESET_ENTRY;
        int[] linkBlocks = grid(rom, linkAttr, linkW * linkH), lookBlocks = grid(rom, lookAttr, w * h);

        // Steps of the new room: where each comes from (a tileset, its block, which quarter).
        Step[][] steps = new Step[h * 2][w * 2];
        for (int y = 0; y < h * 2; y++) for (int x = 0; x < w * 2; x++) steps[y][x] = new Step(false, lookBlocks[y / 2 * w + x / 2], (y % 2) * 2 + x % 2);
        if (r.carpet) { // the Mobile Adapter emblem on the carpet (steps 4-5 of row 5): the carpet from the row below
            steps[5][4] = steps[6][4];
            steps[5][5] = steps[6][5];
        }
        for (int sx = FURNITURE_X; sx < FURNITURE_X + FURNITURE_W; sx++) {
            int sy = FURNITURE_Y;
            steps[sy][sx + r.shift] = new Step(true, linkBlocks[sy / 2 * linkW + sx / 2], (sy % 2) * 2 + sx % 2);
        }

        byte[] lookMeta = slice(rom, rom(rom[lookSet + 3] & 0xFF, u16(rom, lookSet + 4)), BLOCKS * 16),
                linkMeta = slice(rom, rom(rom[linkSet + 3] & 0xFF, u16(rom, linkSet + 4)), BLOCKS * 16),
                lookColl = slice(rom, rom(rom[lookSet + 6] & 0xFF, u16(rom, lookSet + 7)), BLOCKS * 4),
                linkColl = slice(rom, rom(rom[linkSet + 6] & 0xFF, u16(rom, linkSet + 7)), BLOCKS * 4),
                lookPal = slice(rom, rom(PALMAP_BANK, u16(rom, lookSet + 13)), PALMAP),
                linkPal = slice(rom, rom(PALMAP_BANK, u16(rom, linkSet + 13)), PALMAP);
        byte[] lookGfx = Arrays.copyOf(Gen2Pic.decompress(rom, rom(rom[lookSet] & 0xFF, u16(rom, lookSet + 1))), TILES * TILE),
                linkGfx = Arrays.copyOf(Gen2Pic.decompress(rom, rom(rom[linkSet] & 0xFF, u16(rom, linkSet + 1))), TILES * TILE);

        // Tile ids of the look's tileset that its own steps here use; the rest are free for the furniture's.
        boolean[] used = new boolean[256];
        for (Step[] row : steps) for (Step s : row) if (!s.link) for (int t : s.tiles(lookMeta)) used[t] = true;
        Map<Integer, Integer> moved = new LinkedHashMap<>(); // the link tileset's tile id -> the new one
        int next = 0;
        for (Step[] row : steps) {
            for (Step s : row) {
                if (!s.link) continue;
                for (int t : s.tiles(linkMeta)) {
                    if (moved.containsKey(t)) continue;
                    while (next < 0xE0 && (used[next] || next >= 0x60 && next < 0x80)) next++;
                    if (next >= 0xE0) return false;
                    moved.put(t, next);
                    used[next] = true;
                }
            }
        }
        byte[] gfx = lookGfx.clone(), palmap = lookPal.clone();
        moved.forEach((from, to) -> {
            System.arraycopy(linkGfx, slot(from) * TILE, gfx, slot(to) * TILE, TILE);
            int pal = nibble(linkPal, from);
            palmap[to / 2] = (byte) (to % 2 == 1 ? palmap[to / 2] & 0x0F | pal << 4 : palmap[to / 2] & 0xF0 | pal);
        });

        // The blocks: the look's own where nothing changed, else a new metatile (+ collision) after its 64.
        ByteArrayOutputStream meta = new ByteArrayOutputStream(), coll = new ByteArrayOutputStream();
        meta.writeBytes(lookMeta);
        coll.writeBytes(lookColl);
        byte[] blocks = new byte[w * h];
        int count = BLOCKS;
        for (int by = 0; by < h; by++) {
            for (int bx = 0; bx < w; bx++) {
                byte[] m = new byte[16], c = new byte[4];
                boolean own = true;
                for (int q = 0; q < 4; q++) {
                    Step s = steps[by * 2 + q / 2][bx * 2 + q % 2];
                    own &= !s.link && s.block == lookBlocks[by * w + bx] && s.quarter == q;
                    int[] t = s.tiles(s.link ? linkMeta : lookMeta);
                    for (int k = 0; k < 4; k++) {
                        int tile = s.link ? moved.get(t[k]) : t[k];
                        m[(q / 2 * 2 + k / 2) * 4 + q % 2 * 2 + k % 2] = (byte) tile;
                    }
                    c[q] = (s.link ? linkColl : lookColl)[s.block * 4 + s.quarter];
                }
                if (own) {
                    blocks[by * w + bx] = (byte) lookBlocks[by * w + bx];
                    continue;
                }
                meta.writeBytes(m);
                coll.writeBytes(c);
                blocks[by * w + bx] = (byte) count++;
            }
        }

        int gfxAt = place(rom, DATA_BANK, lz(gfx)), metaAt = place(rom, DATA_BANK, meta.toByteArray()),
                collAt = place(rom, DATA_BANK, coll.toByteArray()), blocksAt = place(rom, DATA_BANK, blocks),
                palAt = place(rom, PALMAP_BANK, palmap);
        if (gfxAt < 0 || metaAt < 0 || collAt < 0 || blocksAt < 0 || palAt < 0) return false;
        int set = TILESETS + r.tileset * TILESET_ENTRY;
        System.arraycopy(rom, lookSet, rom, set, TILESET_ENTRY); // anim and the unused bytes as the look's
        pointer(rom, set, gfxAt, true);
        pointer(rom, set + 3, metaAt, true);
        pointer(rom, set + 6, collAt, true);
        pointer(rom, set + 13, palAt, false);
        rom[link + 1] = (byte) r.tileset;
        rom[linkAttr] = rom[lookAttr]; // border block
        rom[linkAttr + 2] = (byte) w;
        pointer(rom, linkAttr + 3, blocksAt, true);
        if (r.shift != 0) shiftEvents(rom, linkAttr, r.shift);
        return true;
    }

    /** One step of the new room: from the link room's tileset (link) or the look's, its block and quarter (0-3). */
    private record Step(boolean link, int block, int quarter) {
        /** Its four tile ids: top left, top right, bottom left, bottom right. */
        int[] tiles(byte[] meta) {
            int at = block * 16 + (quarter / 2) * 8 + (quarter % 2) * 2;
            return new int[] {meta[at] & 0xFF, meta[at + 1] & 0xFF, meta[at + 4] & 0xFF, meta[at + 5] & 0xFF};
        }
    }

    /** Moves the room's warps, bg events and objects shift steps along x (coord events: the Cable Club rooms have none). */
    private static void shiftEvents(byte[] rom, int attr, int shift) {
        int at = rom(rom[attr + 6] & 0xFF, u16(rom, attr + 9)) + 2;
        int warps = rom[at++] & 0xFF;
        for (int i = 0; i < warps; i++, at += 5) rom[at + 1] += (byte) shift;
        at += 1 + (rom[at] & 0xFF) * 8;
        int bgs = rom[at++] & 0xFF;
        for (int i = 0; i < bgs; i++, at += 5) rom[at + 1] += (byte) shift;
        int objects = rom[at++] & 0xFF;
        for (int i = 0; i < objects; i++, at += 13) rom[at + 2] += (byte) shift;
    }

    /** The tiles as LZ literals of at most 1024 bytes (LZ_LONG), then the end byte. */
    static byte[] lz(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int at = 0; at < data.length; at += 1024) {
            int n = Math.min(1024, data.length - at) - 1;
            out.write(LZ_LONG_LITERAL | n >> 8);
            out.write(n & 0xFF);
            out.write(data, at, n + 1);
        }
        out.write(LZ_END);
        return out.toByteArray();
    }

    /** Writes data into a run of zeros at the end of the bank (below anything already there); its offset, or -1. */
    private static int place(byte[] rom, int bank, byte[] data) {
        int start = (bank + 1) * BANK - data.length - 16; // a little room after it
        while (start >= bank * BANK) {
            int hit = -1;
            for (int i = start; i < start + data.length + 16; i++) if (rom[i] != 0) hit = i;
            if (hit < 0) break;
            start = hit - data.length - 16;
        }
        if (start < bank * BANK) return -1;
        System.arraycopy(data, 0, rom, start, data.length);
        return start;
    }

    /** A bank + address (withBank) or just the address at at. */
    private static void pointer(byte[] rom, int at, int offset, boolean withBank) {
        int address = BANK + offset % BANK;
        if (withBank) rom[at++] = (byte) (offset / BANK);
        rom[at] = (byte) address;
        rom[at + 1] = (byte) (address >> 8);
    }

    private static int header(byte[] rom, String[][] ids, String map) {
        for (int g = 1; g < ids.length; g++) {
            for (int n = 1; n < ids[g].length; n++) {
                if (map.equals(ids[g][n])) return rom(0x25, u16(rom, MAP_GROUPS + (g - 1) * 2)) + (n - 1) * HEADER;
            }
        }
        return -1;
    }

    private static int[] grid(byte[] rom, int attr, int n) {
        int at = rom(rom[attr + 3] & 0xFF, u16(rom, attr + 4));
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = rom[at + i] & 0xFF;
        return out;
    }

    /** A tile id's place in the decompressed graphics: 0-$5F, then $80-$DF after them. */
    private static int slot(int tile) {
        return tile < 0x80 ? tile : 0x60 + tile - 0x80;
    }

    private static int nibble(byte[] palmap, int tile) {
        int b = palmap[tile / 2] & 0xFF;
        return (tile % 2 == 1 ? b >> 4 : b) & 0x0F;
    }

    private static byte[] slice(byte[] rom, int at, int n) {
        return Arrays.copyOfRange(rom, at, at + n);
    }

    private static int u16(byte[] rom, int at) {
        return (rom[at] & 0xFF) | (rom[at + 1] & 0xFF) << 8;
    }

    private static int rom(int bank, int address) {
        return bank * BANK + address - BANK;
    }
}

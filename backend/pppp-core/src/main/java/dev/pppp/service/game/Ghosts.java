package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;

import dev.pppp.emulator.Bus;
import dev.pppp.emulator.EmulatorHost;
import dev.pppp.service.CartridgeService;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Other players on your map, drawn into your own screen. Every Gold, Silver or Crystal console reports where its
 * player stands each frame it shows, and draws the players who stand on the same map, half see-through, over its
 * picture. Maps match by pret map constant, so Gold and Crystal players meet. Nothing is written to any game: a
 * ghost cannot be bumped into or talked to.
 * <p>
 * The player always sits at screen pixel 64, 60 and the background scrolls under them (hSCX/hSCY, one pixel a
 * frame while walking). The game resets the scroll whenever it redraws the screen (a menu, a warp), so the scroll
 * is anchored to the tile coordinates on every frame the player stands still (scroll on a 16-pixel boundary).
 * wXCoord/wYCoord flip to the next tile a frame or two before the scroll ends, so the position comes from the
 * scroll alone. Addresses from pret's pokegold.sym and pokecrystal11.sym; checked against the real ROMs.
 */
@Service
public class Ghosts {
    private static final Logger log = LoggerFactory.getLogger(Ghosts.class);

    /**
     * mapGroup: wMapGroup (wMapNumber, wYCoord, wXCoord follow); playerStruct: wPlayerStruct (object_struct:
     * OBJECT_SPRITE at 0, OBJECT_DIRECTION at 8); scriptMode: wScriptMode (SCRIPT_READ = 1 while a script, a text
     * box or a menu runs); windowStackSize: wWindowStackSize; battleMode: wBattleMode; scroll: hSCX (hSCY next);
     * sprites: OverworldSprites (data/sprites/sprites.asm).
     */
    record Layout(int mapGroup, int playerStruct, int scriptMode, int windowStackSize, int battleMode,
                          int scroll, int sprites) {}

    static final Layout GOLD_SILVER = new Layout(0xDA00, 0xD1FD, 0xD15E, 0xCEAF, 0xD116, 0xFFD1, rom(0x05, 0x47DE)),
            CRYSTAL = new Layout(0xDCB5, 0xD4D6, 0xD437, 0xCF78, 0xD22D, 0xFFCF, rom(0x05, 0x4736));

    /** Where the player's sprite sits on screen (its OAM entries: y 76, x 72). */
    static final int SCREEN_X = 64, SCREEN_Y = 60;
    private static final int SIZE = 16, SCREEN_W = 160, SCREEN_H = 144;
    private static final int OBJECT_PALETTE = 6, OBJECT_DIRECTION = 8, SCRIPT_READ = 1, WALKING_SPRITE = 1, SPRITE_CHRIS = 1,
            SPRITE_ENTRY = 6, FRAME_BYTES = 4 * 16, NUM_SPRITES = 0x66; // overworld_sprite: dw gfx; db size, bank, type, palette
    /** The link rooms: each pair has its own, so there a player sees only their partner (on the chair of the friend object,
     *  which PokecenterDig.invisibleFriend hides). */
    private static final Set<String> LINK_ROOMS = Set.of("TRADE_CENTER", "COLOSSEUM", "TIME_CAPSULE",
            "MOBILE_TRADE_ROOM", "MOBILE_BATTLE_ROOM");
    /** constants/sprite_data_constants.asm PAL_OW_*: red, blue, green, brown, pink, silver, tree, rock (the main colour). */
    private static final int[] PALETTE_MAIN = {0xE04848, 0x4878E8, 0x38A048, 0xA06830, 0xF070B0, 0x9098A0, 0x58A048, 0x907050};
    private static final int SKIN = 0xF8D0A8, OUTLINE = 0x181818;
    /** How much of the ghost shows over the game, out of 256. */
    private static final int ALPHA = 192;

    /**
     * A player on a map: world pixels of their sprite's top left, and the 16x16 frame to draw (0 = see-through; null:
     * nothing to draw, their ROM is not readable here); free: in the overworld with no menu, text box or battle open;
     * glitched: they walk in PlayerSprites.GLITCH.
     */
    record Spot(String map, int x, int y, int[] sprite, boolean free, boolean glitched) {}

    /**
     * Where a player stands, as one process tells the others (console workers, through the brain): what Spot holds,
     * with the sprite as its ROM key (cartridge, sprite id, palette, facing) instead of pixels; palette has GLITCHED added
     * for one in that colour. map null: gone.
     */
    public record Mark(String user, String map, int x, int y, String cartridge, int sprite, int palette, int facing,
                       boolean free) {}

    /** A player on someone's screen (a ghost, or themselves): whose, and the screen pixel of the sprite's top left (may be off the edge). */
    public record OnScreen(String user, int x, int y) {}

    /** sprites: frames by sprite id << 3 | palette. */
    private record Game(Layout at, byte[] rom, String[][] maps, Map<Integer, int[][]> sprites) {}

    /** A ghost as drawn into a frame: its 16x16 sprite and the screen pixel of its top left. */
    record Drawn(int[] sprite, int x, int y) {}

    /** The scroll's anchor: scroll = anchor + 16 * tile while standing still. Per player, owned by their console's thread. */
    private static final class Camera {
        int anchorX, anchorY;
        boolean anchored;
        String map;
    }

    private final CartridgeService cartridges;
    private final Map<String, Optional<Game>> games = new ConcurrentHashMap<>();
    private final Map<String, Camera> cameras = new ConcurrentHashMap<>();
    private final Map<String, Spot> spots = new ConcurrentHashMap<>();
    /** This process's own consoles' players (the rest of spots came through apply), and what changed() last gave out. */
    private final Map<String, Mark> marks = new ConcurrentHashMap<>(), sent = new ConcurrentHashMap<>();
    /** Players from other processes, as apply got them. */
    private final Map<String, Mark> remote = new ConcurrentHashMap<>();
    private final Map<String, List<OnScreen>> onScreen = new ConcurrentHashMap<>();
    /** The ghosts each player's last readable frame showed, for the frames whose RAM cannot be read. */
    private final Map<String, List<Drawn>> drawn = new ConcurrentHashMap<>();

    private final PpppProperties.Features features;

    public Ghosts(CartridgeService cartridges, PpppProperties props) {
        this.cartridges = cartridges;
        this.features = props.flags();
        this.radar = props.nearby().radarSteps() * SIZE;
    }

    /**
     * On the player's console thread, for each frame it shows: records where they stand and draws the other
     * players on their map into pixels. A console that is not Gold, Silver or Crystal is left alone.
     */
    public void frame(String userId, String cartridgeId, EmulatorHost host, int[] pixels) {
        Game game = games.computeIfAbsent(cartridgeId, this::load).orElse(null);
        if (game == null) return;
        glitchSelf(userId, pixels);
        Layout at = game.at;
        byte[] map = host.readBytes(at.mapGroup, 4), player = host.readBytes(at.playerStruct, OBJECT_DIRECTION + 1),
                mode = host.readBytes(at.scriptMode, 1), battle = host.readBytes(at.battleMode, 1),
                windows = host.readBytes(at.windowStackSize, 1), scroll = host.readBytes(at.scroll, 2);
        // Another WRAM bank is in (Crystal swaps them many times a second): nothing can be read this frame, so the
        // ghosts stay where the last frame had them instead of blinking out (onScreen keeps the last list too).
        if (map == null || player == null || mode == null || battle == null || windows == null) {
            drawLast(userId, pixels);
            return;
        }
        // In a menu, a text box, a cutscene or a battle the scroll means something else: others keep seeing
        // the player where they last stood, and the player sees no one.
        if (mode[0] == SCRIPT_READ || battle[0] != 0 || windows[0] != 0) {
            Spot was = spots.get(userId);
            Mark m = marks.get(userId);
            if (was != null && was.free && m != null) {
                spots.put(userId, new Spot(was.map, was.x, was.y, was.sprite, false, was.glitched));
                marks.put(userId, new Mark(userId, m.map, m.x, m.y, m.cartridge, m.sprite, m.palette, m.facing, false));
            }
            onScreen.put(userId, List.of());
            drawn.remove(userId);
            return;
        }
        String here = mapId(game, map[0] & 0xFF, map[1] & 0xFF);
        Camera camera = cameras.computeIfAbsent(userId, id -> new Camera());
        int tileY = map[2] & 0xFF, tileX = map[3] & 0xFF, scrollX = scroll[0] & 0xFF, scrollY = scroll[1] & 0xFF;
        if (scrollX % SIZE == 0 && scrollY % SIZE == 0) {
            camera.anchorX = scrollX - SIZE * tileX;
            camera.anchorY = scrollY - SIZE * tileY;
            camera.anchored = true;
            camera.map = here;
        }
        if (!camera.anchored || here == null || !here.equals(camera.map)) {
            spots.remove(userId); // a new map not redrawn yet
            marks.remove(userId);
            onScreen.put(userId, List.of());
            drawn.remove(userId);
            return;
        }
        // Crystal's Colosseum (CableClubRooms) is a step narrower: everyone is placed as in the others' rooms.
        int shift = at == CRYSTAL && "COLOSSEUM".equals(here) ? SIZE : 0;
        int x = world(tileX, scrollX, camera.anchorX) + shift, y = world(tileY, scrollY, camera.anchorY);
        int id = player[0] & 0xFF, palette = player[OBJECT_PALETTE] & 7 | (glitched.contains(userId) ? GLITCHED : 0), facing = player[OBJECT_DIRECTION] >> 2 & 3;
        stand(new Mark(userId, here, x, y, cartridgeId, id, palette, facing, true), sprite(game, id, palette, facing, x, y));
        List<Drawn> ghosts = new ArrayList<>();
        List<OnScreen> seen = inView(userId, here, x, y, ghosts);
        drawAll(userId, pixels, ghosts);
        if (SEATED.contains(here)) {
            int[] seat = seat(host.readBytes(at.playerStruct, OBJECTS * OBJECT_LENGTH), CableClubRooms.chairs(at == CRYSTAL, here));
            if (seat != null && (tileX != seat[0] || tileY != seat[1])) { // sprites stand 4 px above their step
                bracket(pixels, SCREEN_X + SIZE * seat[0] - (x - shift) - 1, SCREEN_Y + SIZE * seat[1] - y + 4);
            }
        }
        onScreen.put(userId, seen);
    }

    /** The rooms with two chairs: pret maps/TradeCenter.asm and Colosseum.asm, the console between (3,4) and (6,4). */
    private static final Set<String> SEATED = Set.of("TRADE_CENTER", "COLOSSEUM");
    private static final int OBJECTS = 13, OBJECT_LENGTH = 0x28, OBJECT_MAP_OBJECT_INDEX = 1, SEAT_GOLD = 0xF8C838;

    /**
     * The player's own chair in a link room (x, y in steps), from the object structs (wPlayerStruct on, OBJECT_LENGTH
     * each): the friend object the room's callback kept (map object 1 sits on the chair at x chairs[0], 2 at
     * chairs[1], row 4) has the other one. null when neither is there.
     */
    public static int[] seat(byte[] structs, int[] chairs) {
        if (structs == null) return null;
        for (int i = 1; i < OBJECTS; i++) {
            int o = i * OBJECT_LENGTH;
            if (structs[o] == 0) continue;
            int index = structs[o + OBJECT_MAP_OBJECT_INDEX];
            if (index == 1) return new int[] {chairs[1], 4};
            if (index == 2) return new int[] {chairs[0], 4};
        }
        return null;
    }

    /**
     * Gold corner brackets round the chair whose step's top left is at x + 1, y: an 18x18 box, the chair (12x13 px,
     * 2-13 across and 3-15 down its step) 3 px from each side.
     */
    static void bracket(int[] pixels, int x, int y) {
        int n = BRACKET;
        for (int k = 0; k < 5; k++) {
            for (int[] c : new int[][] {{k, 0}, {0, k}, {n - 1 - k, 0}, {n - 1, k}, {k, n - 1}, {0, n - 1 - k}, {n - 1 - k, n - 1}, {n - 1, n - 1 - k}}) {
                int px = x + c[0], py = y + c[1];
                if (px < 0 || px >= SCREEN_W || py < 0 || py >= SCREEN_H) continue;
                int i = py * SCREEN_W + px, under = pixels[i];
                pixels[i] = mix(SEAT_GOLD >> 16 & 0xFF, under >> 16 & 0xFF) << 16 | mix(SEAT_GOLD >> 8 & 0xFF, under >> 8 & 0xFF) << 8
                        | mix(SEAT_GOLD & 0xFF, under & 0xFF);
            }
        }
    }

    private static final int BRACKET = 18;

    /** One of this process's players stands here (frame, each frame they are free). */
    void stand(Mark m, int[] sprite) {
        spots.put(m.user, new Spot(m.map, m.x, m.y, sprite, true, (m.palette & GLITCHED) != 0));
        marks.put(m.user, m);
    }

    /** The player first, then everyone else on the map within the screen around x, y; their sprites into ghosts. */
    private List<OnScreen> inView(String userId, String here, int x, int y, List<Drawn> ghosts) {
        List<OnScreen> seen = new ArrayList<>(List.of(new OnScreen(userId, SCREEN_X, SCREEN_Y)));
        spots.forEach((other, s) -> {
            int sx = SCREEN_X + s.x - x, sy = SCREEN_Y + s.y - y;
            if (other.equals(userId) || !here.equals(s.map) || !sees(userId, other, here) || sx <= -SIZE || sx >= SCREEN_W
                    || sy <= -SIZE || sy >= SCREEN_H) return;
            if (s.sprite != null) {
                int[] pic = s.glitched ? glitchSprite(s.sprite, tick()) : s.sprite;
                ghosts.add(new Drawn(pic, sx, sy));
            }
            seen.add(new OnScreen(other, sx, sy));
        });
        return List.copyOf(seen);
    }

    /**
     * This process's players whose Mark changed since the last call (a console worker sends them to the brain),
     * and a gone Mark (map null) for each one no longer standing anywhere.
     */
    public synchronized List<Mark> changed() {
        List<Mark> out = new ArrayList<>();
        marks.forEach((user, m) -> {
            if (!m.equals(sent.put(user, m))) out.add(m);
        });
        for (String user : List.copyOf(sent.keySet())) {
            if (!marks.containsKey(user) && sent.remove(user) != null) out.add(new Mark(user, null, 0, 0, null, 0, 0, 0, false));
        }
        return out;
    }

    /** Players from other processes: drawn on this process's screens, and on the brain read by onScreen, radar, where. */
    public void apply(List<Mark> from) {
        for (Mark m : from) {
            if (marks.containsKey(m.user)) continue; // ours: this process knows better
            if (m.map == null) {
                remote.remove(m.user);
                spots.remove(m.user);
                continue;
            }
            Game game = m.cartridge == null ? null : games.computeIfAbsent(m.cartridge, this::load).orElse(null);
            remote.put(m.user, m);
            spots.put(m.user, new Spot(m.map, m.x, m.y, game == null ? null : sprite(game, m.sprite, m.palette, m.facing, m.x, m.y), m.free,
                    (m.palette & GLITCHED) != 0));
        }
    }

    /** Every player this process knows of, for a worker that (re)connects. */
    public List<Mark> all() {
        List<Mark> out = new ArrayList<>(remote.values());
        out.addAll(marks.values());
        return out;
    }

    /** Reconnected to the brain: drop what came from others (the brain sends them again) and send ours again. */
    public synchronized void reconnected() {
        remote.keySet().forEach(spots::remove);
        remote.clear();
        sent.clear();
    }

    /**
     * Who is on the player's screen in the frame just drawn: the player themselves first, then the ghosts. Empty in a
     * menu, a text box, a battle, a link room or while a new map loads.
     */
    public List<OnScreen> onScreen(String userId) {
        List<OnScreen> drawnHere = onScreen.get(userId);
        if (drawnHere != null) return drawnHere;
        Spot s = spots.get(userId); // a player on another process (the brain's view): worked out from the spots
        return s == null || !s.free ? List.of() : inView(userId, s.map, s.x, s.y, new ArrayList<>());
    }

    /** pppp.nearby.radar-steps: how far the radar reaches in either direction (the screen shows about 4 to each side). */
    private final int radar;

    /**
     * The radar: other players on the player's map, off their screen but within pppp.nearby.radar-steps steps, at the screen pixel their
     * sprite's top left would be (off the edge). Empty whenever onScreen is (a menu, a battle, a link room).
     */
    public List<OnScreen> radar(String userId) {
        if (!features.on(Feature.RADAR)) return List.of();
        Spot me = spots.get(userId);
        if (me == null || LINK_ROOMS.contains(me.map) || onScreen(userId).isEmpty()) return List.of();
        List<OnScreen> near = new ArrayList<>();
        spots.forEach((other, s) -> {
            int dx = s.x - me.x, dy = s.y - me.y, sx = SCREEN_X + dx, sy = SCREEN_Y + dy;
            boolean visible = sx > -SIZE && sx < SCREEN_W && sy > -SIZE && sy < SCREEN_H;
            if (other.equals(userId) || !me.map.equals(s.map) || visible || Math.max(Math.abs(dx), Math.abs(dy)) > radar) return;
            near.add(new OnScreen(other, sx, sy));
        });
        return near;
    }

    /** Where a free player stands: map and world pixels of their sprite's top left (16 per step). */
    public record Where(String map, int x, int y) {}

    /**
     * Where the player stood in the frame just drawn, or null in a menu, a text box, a battle, a link room or while a
     * new map loads (no one on their screen then, not even themselves).
     */
    public Where where(String userId) {
        Spot s = spots.get(userId);
        return s == null || LINK_ROOMS.contains(s.map) || onScreen(userId).isEmpty() ? null : new Where(s.map, s.x, s.y);
    }

    /** Where the player last stood free in the overworld: kept through a battle (Bloodstains), null in a link room or a fresh map. */
    public Where lastStood(String userId) {
        Spot s = spots.get(userId);
        return s == null || LINK_ROOMS.contains(s.map) ? null : new Where(s.map, s.x, s.y);
    }

    /** Who is at the other end of a player's link cable (null: none): PlayerConsoles here, the link sessions on the brain. */
    private volatile Function<String, String> peers = user -> null;
    /** This process's players walking in PlayerSprites.GLITCH, and where their own sprite's pixels are on their screen. */
    private final Set<String> glitched = ConcurrentHashMap.newKeySet();
    private final Map<String, boolean[]> selves = new ConcurrentHashMap<>();
    /** Added to a Mark's palette (PAL_OW_*, 0-7). */
    private static final int GLITCHED = 8;

    public void peers(Function<String, String> peers) {
        this.peers = peers;
    }

    /** The player walks in PlayerSprites.GLITCH, or no longer. */
    public void glitched(String userId, boolean on) {
        if (on) glitched.add(userId);
        else glitched.remove(userId);
    }

    /**
     * Frame hook: where a glitched player's own sprite is on their screen, from the four objects the game shows it with
     * (its graphics are always the first 12 tiles, standing at $8000, walking at $8800). Works in a text box or a menu
     * too. Legs behind tall grass are left out, and so is everything when the objects are not there (battle, Pack).
     */
    public Consumer<Bus> self(String userId) {
        return bus -> {
            if (!glitched.contains(userId)) {
                selves.remove(userId);
                return;
            }
            boolean[] mask = new boolean[SIZE * SIZE];
            int found = 0, vbk = bus.getByte(0xFF4F) & 1;
            for (int o = 0xFE00; o < 0xFEA0; o += 4) {
                int y = bus.getByte(o) - 16 - SCREEN_Y, x = bus.getByte(o + 1) - 8 - SCREEN_X, tile = bus.getByte(o + 2);
                if (y != 0 && y != 8 || x != 0 && x != 8 || (tile & 0x7F) >= 12) continue;
                int corner = 1 << y / 4 + x / 8, attributes = bus.getByte(o + 3);
                if ((found & corner) != 0) continue;
                found |= corner;
                if ((attributes & 0x80) != 0) continue; // behind the grass
                bus.setByte(0xFF4F, attributes >> 3 & 1);
                for (int row = 0; row < 8; row++) {
                    int at = 0x8000 + tile * 16 + ((attributes & 0x40) != 0 ? 7 - row : row) * 2;
                    int bits = bus.getByte(at) | bus.getByte(at + 1);
                    for (int col = 0; col < 8; col++) {
                        mask[(y + row) * SIZE + x + col] = (bits >> ((attributes & 0x20) != 0 ? col : 7 - col) & 1) != 0;
                    }
                }
            }
            bus.setByte(0xFF4F, vbk);
            if (found == 15) selves.put(userId, mask);
            else selves.remove(userId);
        };
    }

    /** The player's own sprite glitched in place, as everyone else sees it. */
    private void glitchSelf(String userId, int[] pixels) {
        boolean[] mask = selves.get(userId);
        if (mask == null) return;
        int[] sprite = new int[SIZE * SIZE];
        for (int i = 0; i < sprite.length; i++) {
            if (mask[i]) sprite[i] = 0xFF000000 | pixels[(SCREEN_Y + i / SIZE) * SCREEN_W + SCREEN_X + i % SIZE];
        }
        int[] glitch = glitchSprite(sprite, tick());
        for (int i = 0; i < sprite.length; i++) {
            // a torn slice cannot show the ground that was behind it: it leaves a dark gap
            if (glitch[i] != 0 || mask[i]) pixels[(SCREEN_Y + i / SIZE) * SCREEN_W + SCREEN_X + i % SIZE] = glitch[i] & 0xFFFFFF;
        }
    }

    /** The glitch's clock: 60 a second whatever the game's speed, in steps of 6 so a still screen changes 10 times a second. */
    private static int tick() {
        return (int) (System.currentTimeMillis() / 100 % 900) * 6;
    }

    /** Everyone sees everyone on a map, but in a link room only their own partner. */
    private boolean sees(String viewer, String other, String map) {
        return !LINK_ROOMS.contains(map) || other.equals(peers.apply(viewer));
    }

    /** The player left: they vanish from everyone's screen. */
    public void leave(String userId) {
        spots.remove(userId);
        marks.remove(userId);
        remote.remove(userId);
        cameras.remove(userId);
        onScreen.remove(userId);
        drawn.remove(userId);
    }

    /** Draws these ghosts into the player's frame and remembers them for drawLast. */
    void drawAll(String userId, int[] pixels, List<Drawn> ghosts) {
        for (Drawn g : ghosts) draw(pixels, g.sprite, g.x, g.y);
        drawn.put(userId, List.copyOf(ghosts));
    }

    /** Draws the ghosts of the player's last readable frame again. */
    void drawLast(String userId, int[] pixels) {
        for (Drawn g : drawn.getOrDefault(userId, List.of())) draw(pixels, g.sprite, g.x, g.y);
    }

    /**
     * World pixel of a coordinate: 16 * tile, plus how far the scroll has moved off that tile, which is within a
     * step (a ledge hop is two) of it; a byte's wrap-around covers the scroll register's.
     */
    static int world(int tile, int scroll, int anchor) {
        return SIZE * tile + (byte) (scroll - anchor - SIZE * tile);
    }

    /** Blends sprite (16x16, 0 = see-through) into the 160x144 screen with its top left at x, y, clipped. */
    static void draw(int[] pixels, int[] sprite, int x, int y) {
        for (int row = Math.max(0, -y); row < SIZE && y + row < SCREEN_H; row++) {
            for (int col = Math.max(0, -x); col < SIZE && x + col < SCREEN_W; col++) {
                int c = sprite[row * SIZE + col];
                if (c == 0) continue;
                int i = (y + row) * SCREEN_W + x + col, under = pixels[i];
                pixels[i] = mix(c >> 16 & 0xFF, under >> 16 & 0xFF) << 16 | mix(c >> 8 & 0xFF, under >> 8 & 0xFF) << 8
                        | mix(c & 0xFF, under & 0xFF);
            }
        }
    }

    private static final int GLITCH_MAGENTA = 0xFFFF20A0, GLITCH_CYAN = 0xFF00E1E1;

    /**
     * PlayerSprites.GLITCH on a 16x16 sprite (0 = see-through), AAAA++'s effect in small: its main colour turns magenta
     * and cyan by turns, and every AaaaPlusPlus.CYCLE frames it breaks up: torn slices and corrupt blocks, small tears,
     * then a whole moment. Left as it is unless it has a sprite's three colours (a screen fading out).
     */
    static int[] glitchSprite(int[] sprite, int tick) {
        int[] colours = Arrays.stream(sprite).filter(c -> c != 0).distinct().boxed()
                .sorted((a, b) -> light(b) - light(a)).mapToInt(c -> c).toArray();
        if (colours.length != 3) return sprite;
        int main = tick / 24 % 2 == 0 ? GLITCH_MAGENTA : GLITCH_CYAN, step = tick % AaaaPlusPlus.CYCLE;
        int[] out = new int[sprite.length];
        for (int i = 0; i < out.length; i++) out[i] = sprite[i] == colours[1] ? main : sprite[i];
        if (step >= 60) return out;
        Random r = new Random((tick / 6 * 31L + 7) * 0x9E3779B97F4A7C15L);
        boolean burst = step < 30;
        if (burst) {
            int[] scrambled = {colours[0], GLITCH_MAGENTA, colours[2], GLITCH_CYAN};
            for (int b = 0; b < 3; b++) {
                int x0 = r.nextInt(4) * 4, y0 = r.nextInt(4) * 4, kind = r.nextInt(4);
                for (int i = 0; i < 16; i++) {
                    int at = (y0 + i / 4) * SIZE + x0 + i % 4;
                    if (out[at] != 0) out[at] = scrambled[(i % 4 * (i / 4) + i % 2 + kind) & 3];
                }
            }
        }
        for (int s = burst ? 3 : r.nextInt(2); s > 0; s--) {
            int from = r.nextInt(SIZE), to = Math.min(SIZE, from + (burst ? 2 + r.nextInt(3) : 1)),
                    shift = (burst ? 2 + r.nextInt(3) : 1) * (r.nextBoolean() ? 1 : -1);
            for (int y = from; y < to; y++) {
                int[] row = Arrays.copyOfRange(out, y * SIZE, (y + 1) * SIZE);
                for (int x = 0; x < SIZE; x++) out[y * SIZE + x] = x - shift < 0 || x - shift >= SIZE ? 0 : row[x - shift];
            }
        }
        return out;
    }

    private static int light(int c) {
        return (c >> 16 & 0xFF) + (c >> 8 & 0xFF) + (c & 0xFF);
    }

    private static int mix(int top, int under) {
        return (top * ALPHA + under * (256 - ALPHA)) >> 8;
    }

    /**
     * The frame a walking sprite shows: its graphics are six 16x16 frames (down, up, left; then the same walking),
     * right is left mirrored. Mid-step shows the walking frame, down and up mirrored on every other step.
     */
    private static int[] sprite(Game game, int id, int markPalette, int facing, int x, int y) {
        int palette = markPalette & 7; // without GLITCHED
        // The palette the game draws them in (OBJECT_PALETTE): their own, or the colour they picked (PlayerSprites).
        int[][] frames = game.sprites.computeIfAbsent(id << 3 | palette, k -> frames(game.rom, game.at.sprites, id, palette));
        if (frames == null) frames = game.sprites.computeIfAbsent(SPRITE_CHRIS << 3 | palette, k -> frames(game.rom, game.at.sprites, SPRITE_CHRIS, palette));
        int[] frame = {0, 1, 2, 2}; // by facing: DOWN, UP, LEFT, RIGHT (OBJECT_DIRECTION >> 2)
        int offset = Math.floorMod(x, SIZE) + Math.floorMod(y, SIZE);
        boolean walking = offset >= 4 && offset < 12, mirror = facing == 3;
        if (walking && facing < 2 && Math.floorDiv(x + y, SIZE) % 2 != 0) mirror = true;
        return frames[(walking ? 3 : 0) + frame[facing] + (mirror ? 6 : 0)];
    }

    /**
     * Frames 0-5 as drawn, 6-11 mirrored, from a ROM and its OverworldSprites table, in palette (null: the sprite's own;
     * also PlayerSprites' previews); null when the id is no walking sprite of this ROM.
     */
    static int[][] frames(byte[] rom, int table, int id) {
        return frames(rom, table, id, null);
    }

    static int[][] frames(byte[] rom, int table, int id, Integer paletteOverride) {
        if (id < 1 || id > NUM_SPRITES) return null;
        int entry = table + (id - 1) * SPRITE_ENTRY;
        int address = (rom[entry] & 0xFF) | (rom[entry + 1] & 0xFF) << 8, bank = rom[entry + 3] & 0xFF,
                type = rom[entry + 4] & 0xFF, palette = rom[entry + 5] & 7;
        int gfx = rom(bank, address);
        if (type != WALKING_SPRITE || address < 0x4000 || gfx + 6 * FRAME_BYTES > rom.length) return null;
        if (paletteOverride != null) palette = paletteOverride & 7;
        int[] colours = {0, 0xFF000000 | SKIN, 0xFF000000 | PALETTE_MAIN[palette], 0xFF000000 | OUTLINE};
        int[][] out = new int[12][SIZE * SIZE];
        for (int f = 0; f < 6; f++) {
            for (int tile = 0; tile < 4; tile++) { // top left, top right, bottom left, bottom right
                for (int row = 0; row < 8; row++) {
                    int at = gfx + f * FRAME_BYTES + tile * 16 + row * 2, lo = rom[at] & 0xFF, hi = rom[at + 1] & 0xFF;
                    for (int col = 0; col < 8; col++) {
                        int c = colours[(lo >> 7 - col & 1) | (hi >> 7 - col & 1) << 1];
                        int px = tile % 2 * 8 + col, py = tile / 2 * 8 + row;
                        out[f][py * SIZE + px] = c;
                        out[f + 6][py * SIZE + SIZE - 1 - px] = c;
                    }
                }
            }
        }
        return out;
    }

    private static String mapId(Game game, int group, int number) {
        return group >= 1 && group < game.maps.length && number >= 1 && number < game.maps[group].length
                ? game.maps[group][number] : null;
    }

    private Optional<Game> load(String cartridgeId) {
        try {
            byte[] rom = Files.readAllBytes(cartridges.require(cartridgeId));
            Boolean crystal = PokemonGen2.crystal(rom);
            if (crystal == null) return Optional.empty();
            return Optional.of(new Game(crystal ? CRYSTAL : GOLD_SILVER, rom, PokemonGen2.mapConstants(crystal),
                    new ConcurrentHashMap<>()));
        } catch (IOException | RuntimeException e) {
            log.warn("No ghosts for {}: {}", cartridgeId, e.getMessage());
            return Optional.empty();
        }
    }

    private static int rom(int bank, int address) {
        return bank * 0x4000 + address - 0x4000;
    }
}

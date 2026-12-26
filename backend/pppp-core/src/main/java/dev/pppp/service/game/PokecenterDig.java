package dev.pppp.service.game;

import dev.pppp.service.CartridgeService;
import dev.pppp.service.PlayerConsoles;
import dev.pppp.emulator.Bus;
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
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Before a link cable goes in, each Gold, Silver or Crystal player digs out to the Cable Club of the Pokémon Center
 * they last walked into, and comes up in front of the receptionist for their link: the trade one (left) or the battle
 * one (middle), facing her. The game's own Dig sound and movement; the stairs then lead down into that Center.
 * <p>
 * How: the game runs one queued "map re-entry" script when the player stands free on the overworld
 * (engine/overworld/events.asm, PlayerEvents: RunMemScript reads wMapReentryScriptQueueFlag, bank, address). Dig can
 * only arrive on a warp tile, so {@link #patch} writes two scripts (trade, battle) into the zero-filled tail of ROM
 * bank 3, built from the bytes of EscapeRopeOrDig.UsedDigOrEscapeRopeScript (engine/events/overworld.asm) in the
 * same bank, so its movement pointers hold: playsound SFX_WARP_TO, applymovement PLAYER .DigOut; then loadmem of
 * wMapGroup, wMapNumber, wXCoord, wYCoord (POKECENTER_2F, the tile below the receptionist) and wDefaultSpawnpoint =
 * SPAWN_N_A, so EnterMapSpawnPoint keeps them; Dig's loadvar VAR_MOVEMENT, PLAYER_NORMAL; newloadmap
 * MAPSETUP_TELEPORT; playsound SFX_WARP_FROM, applymovement PLAYER .DigReturn; turnobject PLAYER, UP; end.
 * The 2F stairs are warp -1, back to wBackupWarpNumber/MapGroup/MapNumber, which arriving by the stairs sets
 * (home/map.asm); {@link #queue} sets them to the 1F stairs of the Center: the one the player stands in, or the one
 * the game respawns at (wLastSpawnMapGroup/Number is the town the player last entered a Center from,
 * EnterMapWarp.SetSpawn; its door is the warp there into a Pokémon Center map).
 * <p>
 * A player may leave where Fly (a town or route) or Dig (a cave or dungeon) would work, or from a Pokémon Center,
 * standing free: no battle, no script, text box or menu, not mid-step or mid-warp, not in the Bug-Catching Contest.
 * Addresses from pret's pokegold.sym, pokesilver.sym and pokecrystal11.sym; constants from
 * constants/ram_constants.asm, map_data_constants.asm and map_setup_constants.asm; Pokecenter2F's objects from
 * maps/Pokecenter2F.asm (the same in both games).
 */
@Service
public class PokecenterDig {
    private static final Logger log = LoggerFactory.getLogger(PokecenterDig.class);

    /**
     * WRAM: wBattleMode, wLinkMode, wScriptRunning (wScriptMode just before), wWindowStackSize, wMapStatus
     * (wMapEventStatus next), wStatusFlags2, wMapReentryScriptQueueFlag (bank, address next), wBackupWarpNumber
     * (wBackupMapGroup, wBackupMapNumber next), wLastSpawnMapGroup (number next), wMapGroup (wMapNumber, wYCoord,
     * wXCoord next), wDefaultSpawnpoint. digScripts: where UsedDigOrEscapeRopeScript may sit in bank 3 (Gold and
     * Silver share the WRAM but not this), the one whose bytes check out is used. Script opcodes
     * (macros/scripts/events.asm): waitbutton, closetext, playsound, applymovement, loadvar, newloadmap, end,
     * turnobject, loadmem.
     */
    record Layout(int battleMode, int linkMode, int scriptRunning, int windowStackSize, int mapStatus,
                  int statusFlags2, int reentryScript, int backupWarp, int lastSpawn, int mapGroup,
                  int defaultSpawnpoint, int[] digScripts, Op op) {}

    record Op(int waitbutton, int closetext, int playsound, int applymovement, int loadvar, int newloadmap, int end,
              int turnobject, int loadmem) {}

    private static final Layout GOLD_SILVER = new Layout(0xD116, 0xD042, 0xD15F, 0xCEAF, 0xD159, 0xD572, 0xD183,
            0xD9F5, 0xD9FB, 0xDA00, 0xCEEC, new int[] {0x4C3F, 0x4C3D},
            new Op(0x53, 0x49, 0x84, 0x68, 0x1E, 0x89, 0x90, 0x75, 0x1B)),
            CRYSTAL = new Layout(0xD22D, 0xC2DC, 0xD438, 0xCF78, 0xD432, 0xD84D, 0xD45C,
                    0xDCAC, 0xDCB2, 0xDCB5, 0xD001, new int[] {0x4C3C},
                    new Op(0x54, 0x49, 0x85, 0x69, 0x1E, 0x8A, 0x91, 0x76, 0x1B));

    private static final int DIG_BANK = 3, SCRIPT_READ = 1, MAPSTATUS_HANDLE = 2, MAPEVENTS_ON = 0,
            BUG_CONTEST_TIMER = 1 << 2, TOWN = 1, ROUTE = 2, CAVE = 4, DUNGEON = 7, MAPSETUP_DOOR = 0xF5,
            MAPSETUP_TELEPORT = 0xF4, SPAWN_N_A = 0xFF, PLAYER = 0, UP = 1, SCRIPT_SIZE = 0x40;
    /** wLinkTimeoutFrames (WRAM bank 0); 12 extensions of 256 frames: 8.5 s + 51 s, about a minute. */
    private static final int GOLD_SILVER_LINK_TIMEOUT = 0xCE5B, CRYSTAL_LINK_TIMEOUT = 0xCF5B, WAIT_EXTENSIONS = 12;
    /** Where the two scripts go: bank 3 is zero from $7a0b (Crystal) / $7a3e (Gold) to its end. */
    private static final int TRADE_SCRIPT = 0x7F00, BATTLE_SCRIPT = TRADE_SCRIPT + SCRIPT_SIZE;
    /** Pokecenter2F: the receptionists stand at (5, 2) trade and (9, 2) battle; the player one step below. */
    private static final int TRADE_X = 5, BATTLE_X = 9, RECEPTIONIST_Y = 3;
    /** The link rooms behind the receptionists. */
    public static final Set<String> LINK_ROOMS = Set.of("TRADE_CENTER", "COLOSSEUM", "TIME_CAPSULE");

    /** tail: the Dig script past its text; pc2f: {group, number} of POKECENTER_2F. */
    record Game(Layout at, PokemonGen2 maps, int tail, int[] pc2f) {}

    private final PlayerConsoles consoles;
    private final CartridgeService cartridges;
    private final Map<String, Optional<Game>> games = new ConcurrentHashMap<>();

    public PokecenterDig(PlayerConsoles consoles, CartridgeService cartridges) {
        this.consoles = consoles;
        this.cartridges = cartridges;
    }

    /**
     * Why the player cannot leave where they are now ("in a battle"), or null when they can: free, or not playing
     * Gold, Silver or Crystal (nothing to check). Their console must be open.
     */
    public String blocker(String userId) {
        Game game = game(userId);
        return game == null ? null : consoles.withBus(userId, bus -> check(game, bus));
    }

    /**
     * Sends the player digging to the receptionist for kind (TRADE or BATTLE), when nothing blocks them. Returns the
     * blocker, as {@link #blocker}.
     */
    public String dig(String userId, String kind) {
        Game game = game(userId);
        return game == null ? null : consoles.withBus(userId, bus -> {
            String why = check(game, bus);
            if (why == null) queue(userId, game, bus, kind);
            return why;
        });
    }

    /**
     * The pret map constant the player stands on ("COLOSSEUM", "POKECENTER_2F"), or null when that cannot be told now
     * (no Gold/Silver/Crystal console, or another WRAM bank switched in).
     */
    public String map(String userId) {
        Game game = game(userId);
        byte[] map = game == null ? null : consoles.readBytes(userId, game.at.mapGroup, 2);
        return map == null ? null : game.maps.mapId(map[0] & 0xFF, map[1] & 0xFF);
    }

    /**
     * Whether the dig is done: the player stands free on the tile below kind's receptionist, facing her (the script
     * ends with that turn, and a queued or running script is not free). False when it cannot be told.
     */
    public boolean atReceptionist(String userId, String kind) {
        Game game = game(userId);
        Boolean at = game == null ? null : consoles.withBus(userId, bus -> atReceptionist(game, bus, kind));
        return Boolean.TRUE.equals(at);
    }

    static boolean atReceptionist(Game game, Bus bus, String kind) {
        Layout at = game.at;
        return check(game, bus) == null && u8(bus, at.mapGroup) == game.pc2f[0] && u8(bus, at.mapGroup + 1) == game.pc2f[1]
                && u8(bus, at.mapGroup + 3) == ("BATTLE".equals(kind) ? BATTLE_X : TRADE_X)
                && u8(bus, at.mapGroup + 2) == RECEPTIONIST_Y;
    }

    Game game(String userId) {
        String cartridge = consoles.game(userId);
        return cartridge == null ? null : games.computeIfAbsent(cartridge, this::load).orElse(null);
    }

    /**
     * Why the player is not free in the overworld (null when they are): WRAM bank 1 out, a battle, a link room, a
     * menu, dialog or event, or mid-step. Then the game touches nothing else (its save RAM is closed).
     */
    static String busy(Game game, Bus bus) {
        Layout at = game.at;
        if (bus.wramBank() != 1) return "busy"; // WRAM bank 1 is out: the game is mid-routine
        if (u8(bus, at.battleMode) != 0) return "in a battle";
        int group = u8(bus, at.mapGroup), number = u8(bus, at.mapGroup + 1);
        String map = game.maps.mapId(group, number);
        if (map == null) return "nowhere yet"; // the title screen or the new-game intro: no map loaded
        if (u8(bus, at.linkMode) != 0 || LINK_ROOMS.contains(map)) return "in a link room";
        if (u8(bus, at.scriptRunning) != 0 || u8(bus, at.scriptRunning - 1) == SCRIPT_READ
                || u8(bus, at.windowStackSize) != 0 || u8(bus, at.reentryScript) != 0) {
            return "in a menu, a dialog or an event";
        }
        if (u8(bus, at.mapStatus) != MAPSTATUS_HANDLE || u8(bus, at.mapStatus + 1) != MAPEVENTS_ON) return "on the move";
        return null;
    }

    static String check(Game game, Bus bus) {
        String why = busy(game, bus);
        if (why != null) return why;
        Layout at = game.at;
        int group = u8(bus, at.mapGroup), number = u8(bus, at.mapGroup + 1);
        if ((u8(bus, at.statusFlags2) & BUG_CONTEST_TIMER) != 0) return "in the Bug-Catching Contest";
        if (!game.maps.pokecenter(group, number)) {
            int env = game.maps.environment(group, number);
            if (env != TOWN && env != ROUTE && env != CAVE && env != DUNGEON) return "indoors, where neither Fly nor Dig works";
        }
        if (destination(game, bus) == null) return "there is no Pokémon Center to go to yet";
        return null;
    }

    /**
     * Queues the dig, whatever the player is doing (check first). False when there is nowhere to go: they never
     * entered a Pokémon Center. Already on the receptionist's tile, it still runs: it turns them to face her.
     */
    static boolean queue(String userId, Game game, Bus bus, String kind) {
        Layout at = game.at;
        int[] to = destination(game, bus);
        if (to == null) {
            log.warn("No Pokémon Center to dig {} to", userId);
            return false;
        }
        if (to.length > 0) { // the 2F stairs lead back down into this Center (1F), or the respawn one
            bus.setByte(at.backupWarp, to[0]);
            bus.setByte(at.backupWarp + 1, to[1]);
            bus.setByte(at.backupWarp + 2, to[2]);
        }
        int script = "BATTLE".equals(kind) ? BATTLE_SCRIPT : TRADE_SCRIPT;
        bus.setByte(at.reentryScript + 1, DIG_BANK);
        bus.setByte(at.reentryScript + 2, script & 0xFF);
        bus.setByte(at.reentryScript + 3, script >> 8);
        bus.setByte(at.reentryScript, 1); // last: the flag arms it
        log.info("Digging {} to the {} receptionist", userId, kind);
        return true;
    }

    /**
     * Where the dig's 2F stairs lead back down to: {stairs warp, group, number} of this Pokémon Center (1F) or of the
     * respawn one (wLastSpawnMap's door); {} when the player is upstairs already; null when there is none (they never
     * entered a Pokémon Center, or its 2F stairs are not found).
     */
    static int[] destination(Game game, Bus bus) {
        Layout at = game.at;
        int g = u8(bus, at.mapGroup), n = u8(bus, at.mapGroup + 1);
        if (g == game.pc2f[0] && n == game.pc2f[1]) return new int[0];
        if (!game.maps.pokecenter(g, n)) {
            int[] door = game.maps.pokecenterDoor(u8(bus, at.lastSpawn), u8(bus, at.lastSpawn + 1));
            if (door == null) return null;
            g = door[2];
            n = door[3];
        }
        int stairs = game.maps.warpTo(g, n, game.pc2f[0], game.pc2f[1]);
        if (stairs == 0) {
            log.warn("No stairs up in Pokémon Center {}:{}", g, n);
            return null;
        }
        return new int[] {stairs, g, n};
    }

    /**
     * Opens the Cable Club in the player's running game, for testers: sets EVENT_GAVE_MYSTERY_EGG_TO_ELM (the flag the
     * 2F receptionists and ProgressTracker.cableClubOpen check) while they are free in the overworld. They save in the
     * game to keep it. Returns the blocker.
     */
    public String openCableClub(String userId) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        return consoles.withBus(userId, bus -> {
            String why = busy(game, bus);
            if (why != null) return why;
            int flag = Gen2Save.EVENT_GAVE_MYSTERY_EGG_TO_ELM, address = game.maps.eventFlagAddress(flag);
            bus.setByte(address, bus.getByte(address) | 1 << flag % 8);
            log.info("Cable Club opened for {}", userId);
            return null;
        });
    }

    /** Dev only: sends a free player to the map constant's tile (x, y), as Dig's teleport does. Returns the blocker. */
    public String teleport(String userId, String map, int x, int y) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        int[] to = game.maps.map(map);
        if (to == null) return "no map " + map;
        return consoles.withBus(userId, bus -> teleport(game, bus, to, x, y));
    }

    /**
     * Dev only: Red back in Silver Cave Room 3 (EVENT_RED_IN_MT_SILVER, 1890, cleared) and the player on the tile below
     * him (9, 11), to walk up and press A. Returns the blocker, null when sent.
     */
    public String toRed(String userId) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        int events = game.at == CRYSTAL ? 0xDA72 : 0xD7B7, flag = 1890; // wEventFlags (pokecrystal11.sym, pokegold.sym)
        return consoles.withBus(userId, bus -> {
            String why = busy(game, bus);
            if (why != null) return why;
            bus.setByte(events + flag / 8, bus.getByte(events + flag / 8) & ~(1 << flag % 8));
            return teleport(game, bus, game.maps.map("SILVER_CAVE_ROOM_3"), 9, 11);
        });
    }

    /** Dev only: the player's party at 1 HP (PokemonGen2.oneHp), to lose the next battle and black out. */
    public String oneHp(String userId) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        String why = consoles.withBus(userId, bus -> {
            game.maps.oneHp(bus);
            return null;
        });
        return why == null ? "ok" : why;
    }

    /** Dev only: in a trainer battle, the foe on the field down to 1 HP (of 1, so nobody heals it) and the rest fainted. */
    public String weaken(String userId) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        BattleFoe.Layout foe = game.at == CRYSTAL ? BattleFoe.CRYSTAL : BattleFoe.GOLD_SILVER;
        int team = game.at == CRYSTAL ? 0xD288 : 0xDD5D; // wOTPartyMon1 (pokecrystal11.sym, pokegold.sym)
        return consoles.withBus(userId, bus -> {
            if (bus.wramBank() != 1) return "busy, try again";
            if (u8(bus, foe.battleMode()) != 2 || u8(bus, foe.linkMode()) != 0) return "not in a trainer battle";
            int hp = foe.enemy() + BattleFoe.HP;
            boolean out = false; // the struct still holds the last battle's foe while his first one comes out
            for (int i = 0; i < 6; i++) {
                out |= u8(bus, team + i * 0x30) == u8(bus, foe.enemy()) && u8(bus, team + i * 0x30 + 0x1F) == u8(bus, foe.enemy() + BattleFoe.LEVEL);
            }
            if (!out || u8(bus, hp) == 0 && u8(bus, hp + 1) == 0) return "wait until his Pokémon is out";
            for (int i = 0; i < 2; i++) { // HP, max HP
                bus.setByte(hp + i * 2, 0);
                bus.setByte(hp + i * 2 + 1, 1);
            }
            for (int i = 0; i < 6; i++) { // party_struct's HP
                bus.setByte(team + i * 0x30 + 0x22, 0);
                bus.setByte(team + i * 0x30 + 0x23, 0);
            }
            return "ok: hit it once";
        });
    }

    /** Dev only: gives party slot (0-5) Pokérus, "infected", "cured" or "none"; the player saves to keep it. */
    public String pokerus(String userId, int slot, String state) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        String why = consoles.withBus(userId, bus -> game.maps.pokerus(bus, slot, state) ? null : "no such party member");
        return why == null ? "ok" : why;
    }

    /** Dev only: puts a Pokémon (species name as the ROM spells it, moves by name) into a running console's party. */
    public String give(String userId, String species, int level, List<String> moves, boolean shiny) {
        Game game = game(userId);
        if (game == null) return "not Gold, Silver or Crystal";
        String why = consoles.withBus(userId, bus -> GiftMon.partyFull(bus, game.maps) ? "party full"
                : GiftMon.add(bus, game.maps, new GiftMon.Spec(species, level, moves, false, shiny), new Random()) ? null
                : "could not add " + species);
        return why == null ? "ok" : why;
    }

    static String teleport(Game game, Bus bus, int[] to, int x, int y) {
        String why = busy(game, bus);
        if (why != null) return why;
        Layout at = game.at;
        bus.setByte(at.mapGroup, to[0]);
        bus.setByte(at.mapGroup + 1, to[1]);
        bus.setByte(at.mapGroup + 2, y);
        bus.setByte(at.mapGroup + 3, x);
        bus.setByte(at.defaultSpawnpoint, SPAWN_N_A); // else a teleport loads the spawn point's map instead
        bus.setByte(at == CRYSTAL ? 0xFF9F : 0xFFA1, MAPSETUP_TELEPORT); // hMapEntryMethod (pokecrystal11.sym, pokegold.sym)
        bus.setByte(at.mapStatus, 1); // MAPSTATUS_ENTER: the overworld loop loads the map
        return null;
    }

    /**
     * The ROM with the two scripts in bank 3 (see the class comment); untouched when it is not Gold, Silver or
     * Crystal as pret has them or the space is not free. Called on the bytes a console inserts.
     */
    public static byte[] patch(byte[] rom) {
        return patch(rom, true, "PPPPv2");
    }

    /**
     * shortTexts: also the shortened nurse, save, field move and box change texts (Feature.SHORT_TEXTS); brand: the
     * receptionists' "<brand> TRADE CENTER." (pppp.brand.name: letters, digits and spaces kept, at most 11).
     */
    public static byte[] patch(byte[] rom, boolean shortTexts, String brand) {
        Game game = game(rom).orElse(null);
        if (game == null) return rom;
        byte[] out = rom.clone();
        write(out, game, TRADE_SCRIPT, TRADE_X);
        write(out, game, BATTLE_SCRIPT, BATTLE_X);
        if (game.at == CRYSTAL) keepLook(out);
        shortReceptionists(out, brand);
        if (!shortTexts) return out;
        shortNurse(out);
        shortSave(out);
        shortFieldMoves(out);
        shortBoxChange(out);
        return out;
    }

    /**
     * PokecenterNurseScript (engine/events/std_scripts.asm): no greeting, "Heal?" (Yes/No), "Healing...", no "Your
     * #MON are fully healed", then the goodbye as before. Each greeting's `writetext; promptbutton; sjump .ok` (all
     * jump to the same .ok as the morning one; Crystal's PokéCom ones too) becomes `sjump .ok`, and the return text's
     * `writetext; pause 20` an sjump past it. Crystal uses farwritetext (4B bank addr), Gold/Silver writetext (4C addr);
     * promptbutton/buttonsound is 55/54 and pause 8B/8A. Anything not found as pret has it is left alone.
     */
    static void shortNurse(byte[] rom) {
        int morning = indexOf(rom, text("Good morning!", LINE, "Welcome to our"));
        if (morning < 0) return;
        int[] ref = textRef(rom, morning);
        if (ref == null || !button(rom[ref[0] + ref[1]]) || rom[ref[0] + ref[1] + 1] != SJUMP) return;
        int ok = rom[ref[0] + ref[1] + 2] & 0xFF | (rom[ref[0] + ref[1] + 3] & 0xFF) << 8;
        int base = ref[0] / 0x4000 * 0x4000;
        for (int i = base; i + 8 <= base + 0x4000; i++) {
            int len = (rom[i] & 0xFF) == FARWRITETEXT ? 4 : (rom[i] & 0xFF) == WRITETEXT ? 3 : 0;
            if (len == 0 || !button(rom[i + len]) || rom[i + len + 1] != SJUMP
                    || (rom[i + len + 2] & 0xFF | (rom[i + len + 3] & 0xFF) << 8) != ok) continue;
            rom[i] = (byte) SJUMP;
            rom[i + 1] = (byte) ok;
            rom[i + 2] = (byte) (ok >> 8);
        }
        int healed = indexOf(rom, text("Thank you for", LINE, "waiting."));
        while (healed >= 0) { // also in Crystal's Mobile texts, unused by the nurse
            int[] r = textRef(rom, healed);
            int p = r == null ? -1 : r[0] + r[1];
            if (p >= 0 && ((rom[p] & 0xFF) == 0x8A || (rom[p] & 0xFF) == 0x8B) && rom[p + 1] == 20) {
                int next = (p + 2) % 0x4000 + 0x4000;
                rom[r[0]] = (byte) SJUMP;
                rom[r[0] + 1] = (byte) next;
                rom[r[0] + 2] = (byte) (next >> 8);
            }
            healed = indexOf(rom, text("Thank you for", LINE, "waiting."), healed + 1);
        }
        rewrite(rom, text("We can heal your", LINE), text("Heal?", DONE));
        rewrite(rom, text("OK, may I see your", LINE), text("Healing...", DONE));
    }

    /**
     * The Start menu's save, as short as the nurse: "Would you like to save the game?" becomes "Save?" (Yes/No kept)
     * and "SAVING… DON'T TURN OFF THE POWER." "Saving..." (data/text/common_3.asm, the same in all three games;
     * "SAVING RECORD…" of the link is another text). "<PLAYER> saved the game." stays. Saving over the player's own file
     * no longer asks "There is already a save file. Is it OK to overwrite?" (`ownSaveAsk`).
     */
    static void shortSave(byte[] rom) {
        rewrite(rom, text("Would you like to", LINE, "save the game?", DONE), text("Save?", DONE));
        rewrite(rom, text("SAVING", 0x75, " DON"), text("Saving...", DONE));
        int own = ownSaveAsk(rom);
        if (own >= 0) {
            rom[own] = (byte) 0x18; // jr .ok: the save file is the player's own, so no "Is it OK to overwrite?"
            rom[own + 1] = 0x0B;
        }
    }

    /**
     * AskOverwriteSaveFile's `.yoursavefile` (engine/menus/save.asm, the same in all three games): `ld hl,
     * AlreadyASaveFileText; call SaveTheGame_yesorno; jr nz, .refused; jr .ok; .erase: call ErasePreviousSave; .ok:
     * and a; ret`. Its position, or -1 when not found as pret has it. "There is another save file" (another
     * player's) still asks.
     */
    static int ownSaveAsk(byte[] rom) {
        int at = indexOf(rom, text("There is already a", LINE, "save file."));
        if (at < 0) return -1;
        int local = at % 0x4000 + 0x4000;
        byte[] stub = {0x16, (byte) local, (byte) (local >> 8), (byte) (at / 0x4000)};
        int s = indexOf(rom, stub);
        if (s < 0 || indexOf(rom, stub, s + 1) >= 0) return -1;
        int sl = s % 0x4000 + 0x4000, bank = s / 0x4000 * 0x4000;
        byte[] ld = {0x21, (byte) sl, (byte) (sl >> 8), (byte) 0xCD};
        for (int i = indexOf(rom, ld, bank); i >= 0 && i + 15 <= bank + 0x4000; i = indexOf(rom, ld, i + 1)) {
            if (rom[i + 6] == 0x20 && rom[i + 8] == 0x18 && rom[i + 9] == 0x03 && (rom[i + 10] & 0xFF) == 0xCD
                    && (rom[i + 13] & 0xFF) == 0xA7 && (rom[i + 14] & 0xFF) == 0xC9) return i;
        }
        return -1;
    }

    /**
     * Field moves ask in one word and go (engine/events/overworld.asm, data/text/common_*.asm, the same in all three
     * games): each `_Ask*Text` becomes "Surf?", "Cut?", ... (the Yes/No stays), and the "<MON> used CUT!" line after a
     * yes (also after picking the move in the party menu) says nothing: each `_Use*Text` starts with `text_ram
     * wStringBuffer2` (01 lo hi), which becomes `text_end`. Strength's "<MON> can move boulders." goes too. Surf's and
     * Waterfall's scripts wait for a button after theirs (`writetext; waitbutton`): that becomes an sjump past both.
     * "Nope. Nothing..." and the badge and can't-use texts stay. Anything not found as pret has it is left alone.
     */
    static void shortFieldMoves(byte[] rom) {
        rewrite(rom, text("The water is calm.", LINE, "Want to SURF?", DONE), text("Surf?", DONE));
        rewrite(rom, text("This tree can be", LINE, "CUT!", PARA, "Want to use CUT?", DONE), text("Cut?", DONE));
        rewrite(rom, text("A ", POKE, "MON may be", LINE, "able to move this.", PARA), text("Strength?", DONE));
        rewrite(rom, text("A whirlpool is in", LINE, "the way.", PARA), text("Whirlpool?", DONE));
        rewrite(rom, text("A ", POKE, "MON could be", LINE, "in this tree.", PARA), text("Headbutt?", DONE));
        rewrite(rom, text("This rock looks", LINE, "breakable.", PARA), text("Rock Smash?", DONE));
        rewrite(rom, text("Do you want to use", LINE, "WATERFALL?", DONE), text("Waterfall?", DONE));
        for (Object[] used : USED_TEXTS) {
            int at = usedText(rom, used);
            if (at < 0) continue;
            int wait = waitsAfter(rom, at);
            if (wait >= 0) {
                int next = (wait + 4) % 0x4000 + 0x4000;
                rom[wait] = (byte) SJUMP;
                rom[wait + 1] = (byte) next;
                rom[wait + 2] = (byte) (next >> 8);
            }
            rom[at] = (byte) TEXT_END;
        }
    }

    /** The field moves' "<MON> used ...!" texts, after their `text_ram wStringBuffer1/2` (4F: line). */
    static final Object[][] USED_TEXTS = {{" used", 0x4F, "CUT!"}, {" used", 0x4F, "SURF!"}, {" used", 0x4F, "WATERFALL!"},
            {" used", 0x4F, "STRENGTH!"}, {" can", 0x4F, "move boulders."}, {" used", 0x4F, "WHIRLPOOL!"},
            {" did a", 0x4F, "HEADBUTT!"}, {" used", 0x4F, "ROCK SMASH!"}};

    /** Where the used text (once in the ROM) starts, at its `text_ram`; -1 when absent, repeated or not so. */
    static int usedText(byte[] rom, Object[] parts) {
        byte[] t = text(parts);
        int at = indexOf(rom, t);
        if (at < 3 || indexOf(rom, t, at + 1) >= 0 || rom[at - 3] != 0x01) return -1;
        return at - 3;
    }

    /** The script's `writetext <stub>; waitbutton` for the far text at `far` (its one `text_far` stub), or -1. */
    static int waitsAfter(byte[] rom, int far) {
        int local = far % 0x4000 + 0x4000;
        byte[] stub = {0x16, (byte) local, (byte) (local >> 8), (byte) (far / 0x4000)};
        int s = indexOf(rom, stub);
        if (s < 0 || indexOf(rom, stub, s + 1) >= 0) return -1;
        int sl = s % 0x4000 + 0x4000, bank = s / 0x4000 * 0x4000;
        for (int i = indexOf(rom, new byte[] {(byte) WRITETEXT, (byte) sl, (byte) (sl >> 8)}, bank); i >= 0 && i < bank + 0x4000;
                i = indexOf(rom, new byte[] {(byte) WRITETEXT, (byte) sl, (byte) (sl >> 8)}, i + 1)) {
            int w = rom[i + 3] & 0xFF; // waitbutton: Crystal 54, Gold/Silver 53; then closetext (49 in all three)
            if ((w == 0x53 || w == 0x54) && (rom[i + 4] & 0xFF) == CLOSETEXT) return i;
        }
        return -1;
    }

    /**
     * Bill's PC changes box without asking (engine/menus/save.asm ChangeBoxSaveGame, bank 5): "When you change a #MON
     * BOX, data will be saved. OK?" becomes "Changing to Box n…" (n: `text_decimal wMenuSelection`, the box picked,
     * 1-based; three `text_dots` keep it up for 30 frames), its `call YesNoBox` an `and a` (Yes), and the game saves
     * silently: Crystal's "Saving..." is dropped and its SavedTheGame becomes SaveGameData, Gold/Silver's
     * SavingDontTurnOffThePower (text and save) too. Saving over another player's file still asks (AskOverwriteSaveFile);
     * the player's own is skipped by {@link #ownSaveAsk}. Anything not found as pret has it is left alone.
     */
    static void shortBoxChange(byte[] rom) {
        byte[] old = text("When you change a", LINE, POKE, "MON BOX, data", CONT, "will be saved. OK?", DONE);
        int at = indexOf(rom, old);
        if (at < 0 || indexOf(rom, old, at + 1) >= 0) return;
        int local = at % 0x4000 + 0x4000;
        int stub = indexOf(rom, new byte[] {0x16, (byte) local, (byte) (local >> 8), (byte) (at / 0x4000)});
        if (stub < 0) return;
        int sl = stub % 0x4000 + 0x4000;
        int s = indexOf(rom, new byte[] {(byte) 0xD5, 0x21, (byte) sl, (byte) (sl >> 8), (byte) 0xCD}, stub / 0x4000 * 0x4000);
        if (s < 0 || s / 0x4000 != stub / 0x4000 || (rom[s + 7] & 0xFF) != 0xCD || (rom[s + 15] & 0xFF) != 0xCD) return;
        // push de; ld hl; call MenuTextbox (+4); call YesNoBox (+7); call ExitMenu; jr c; call AskOverwriteSaveFile (+15);
        // jr c; call PauseGameLogic; then Crystal: call SavingDontTurnOffThePower (+23); call SaveBox; pop de (+29);
        // ld a, e; ld [wCurBox], a; call LoadBox; call SavedTheGame (+37). Gold/Silver: call SaveBox; pop de (+26); ld a, e;
        // ld [wCurBox], a; call LoadBox; call SavingDontTurnOffThePower (+34).
        boolean crystal = rom[s + 29] == (byte) 0xD1, gold = rom[s + 26] == (byte) 0xD1;
        // SaveGameData (call _SaveGameData; ret) sits just before AskOverwriteSaveFile, in the same bank
        int saveGameData = (rom[s + 16] & 0xFF | (rom[s + 17] & 0xFF) << 8) - 4;
        int sg = s / 0x4000 * 0x4000 + saveGameData - 0x4000;
        if (!crystal && !gold || (rom[sg] & 0xFF) != 0xCD || (rom[sg + 3] & 0xFF) != 0xC9) return;
        int menuSelection = crystal ? 0xCF74 : 0xCEAB; // wMenuSelection: pokecrystal11.sym, pokegold.sym (= pokesilver.sym)
        byte[] changing = concat(text("Changing to", LINE, "Box "), new byte[] {0x50, 0x09, (byte) menuSelection,
                (byte) (menuSelection >> 8), 0x12, 0x0C, 0x03, 0x50}); // text_decimal 1 byte 2 digits, text_dots 3, text_end
        if (changing.length > old.length) return;
        System.arraycopy(changing, 0, rom, at, changing.length);
        rom[s + 7] = (byte) 0xA7; // and a: carry clear, as a Yes
        rom[s + 8] = rom[s + 9] = 0;
        int call = crystal ? s + 37 : s + 34;
        if (crystal) rom[s + 23] = rom[s + 24] = rom[s + 25] = 0;
        rom[call + 1] = (byte) saveGameData;
        rom[call + 2] = (byte) (saveGameData >> 8);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static boolean button(byte b) {
        return b == 0x54 || b == 0x55;
    }

    /** The one script command that writes the text at `at`: {position, length}, or null when none or several. */
    static int[] textRef(byte[] rom, int at) {
        int local = at % 0x4000 + 0x4000;
        byte[] far = {(byte) FARWRITETEXT, (byte) (at / 0x4000), (byte) local, (byte) (local >> 8)};
        int i = indexOf(rom, far);
        if (i >= 0) return indexOf(rom, far, i + 1) < 0 ? new int[] {i, 4} : null;
        byte[] near = {(byte) WRITETEXT, (byte) local, (byte) (local >> 8)};
        int bank = at / 0x4000 * 0x4000, found = -1;
        for (int j = indexOf(rom, near, bank); j >= 0 && j < bank + 0x4000; j = indexOf(rom, near, j + 1)) {
            if (found >= 0) return null;
            found = j;
        }
        return found < 0 ? null : new int[] {found, 3};
    }

    /**
     * The receptionists' Pokecenter2F texts (maps/Pokecenter2F.asm), rewritten in place: "Welcome to the <pppp.brand.name> TRADE
     * CENTER." / "... BATTLE CENTER." with no "Would you like to ...?" after it; Text_MustSaveGame's question is skipped
     * (the game saves for the link without asking) and "Please come in." with its waitbutton. Each intro's `writetext; yesorno; iffalse .Abort`
     * becomes `writetext; sjump <next command>` (the leftover byte is skipped), the intro ending in a prompt so it
     * still waits for A. Texts are found by their bytes, the script by `writetext <text>` in the same bank; anything not
     * found as pret has it is left alone.
     */
    static void shortReceptionists(byte[] rom, String brand) {
        String name = RomText.word(brand, 11, "");
        String[][] intros = {{"Welcome to CABLE", "TRADE CENTER.", "TRADE"}, {"Welcome to CABLE", "CLUB TRADE CENTER.", "TRADE"},
                {"Welcome to CABLE", "CLUB COLOSSEUM.", "BATTLE"}};
        for (String[] intro : intros) {
            int at = rewrite(rom, text(intro[0], LINE, intro[1]),
                    text("Welcome to the", LINE, (name.isEmpty() ? "" : name + " ") + intro[2], CONT, "CENTER.", PROMPT));
            if (at < 0) continue;
            int bank = at / 0x4000 * 0x4000, local = at % 0x4000 + 0x4000;
            for (int i = bank; i + 7 <= bank + 0x4000; i++) {
                if ((rom[i] & 0xFF) != WRITETEXT || (rom[i + 1] & 0xFF) != (local & 0xFF) || (rom[i + 2] & 0xFF) != local >> 8
                        || (rom[i + 3] & 0xFF) != YESORNO || (rom[i + 4] & 0xFF) != IFFALSE) continue;
                int next = (i + 7) % 0x4000 + 0x4000;
                rom[i + 3] = (byte) SJUMP;
                rom[i + 4] = (byte) next;
                rom[i + 5] = (byte) (next >> 8);
            }
        }
        // Text_MustSaveGame: `writetext; yesorno; iffalse .DidNotSave` becomes `sjump <next command>`, so the game saves for
        // the link without asking (accepting the link already said yes; No only cancelled it).
        int save = indexOf(rom, text("Before opening the", LINE, "link, you must", CONT, "save your game.", DONE));
        if (save >= 0 && indexOf(rom, text("Before opening the", LINE, "link, you must", CONT, "save your game.", DONE), save + 1) < 0) {
            int bank = save / 0x4000 * 0x4000, local = save % 0x4000 + 0x4000;
            for (int i = bank; i + 7 <= bank + 0x4000; i++) {
                if ((rom[i] & 0xFF) != WRITETEXT || (rom[i + 1] & 0xFF) != (local & 0xFF) || (rom[i + 2] & 0xFF) != local >> 8
                        || (rom[i + 3] & 0xFF) != YESORNO || (rom[i + 4] & 0xFF) != IFFALSE) continue;
                jump(rom, i, i + 7);
            }
        }
        // "Please come in." (`writetext; waitbutton; closetext`, waitbutton 54 in Crystal, 53 in Gold/Silver): straight to
        // closetext, so the player walks in once both are connected.
        byte[] comeIn = text("Please come in.", DONE);
        for (int at = indexOf(rom, comeIn); at >= 0; at = indexOf(rom, comeIn, at + 1)) {
            int bank = at / 0x4000 * 0x4000, local = at % 0x4000 + 0x4000;
            for (int i = bank; i + 5 <= bank + 0x4000; i++) {
                int w = rom[i + 3] & 0xFF;
                if ((rom[i] & 0xFF) == WRITETEXT && (rom[i + 1] & 0xFF) == (local & 0xFF) && (rom[i + 2] & 0xFF) == local >> 8
                        && (w == 0x53 || w == 0x54) && (rom[i + 4] & 0xFF) == CLOSETEXT) jump(rom, i, i + 4);
            }
        }
    }

    /** `sjump to` written at `at` (same bank). */
    private static void jump(byte[] rom, int at, int to) {
        int local = to % 0x4000 + 0x4000;
        rom[at] = (byte) SJUMP;
        rom[at + 1] = (byte) local;
        rom[at + 2] = (byte) (local >> 8);
    }

    /** Script opcodes (macros/scripts/events.asm, the same in all three) and text control bytes (charmap.asm). */
    private static final int WRITETEXT = 0x4C, FARWRITETEXT = 0x4B, YESORNO = 0x4E, IFFALSE = 0x08, SJUMP = 0x03,
            CLOSETEXT = 0x49, TEXT_END = 0x50;
    private static final Object LINE = 0x4F, PARA = 0x51, CONT = 0x55, PROMPT = 0x58, DONE = 0x57, POKE = 0x54;

    /** Where old starts (once in the ROM) after writing new over it, ended by `done`; -1 when absent or too short. */
    private static int rewrite(byte[] rom, byte[] old, byte[] replacement) {
        int at = indexOf(rom, old);
        if (at < 0 || indexOf(rom, old, at + 1) >= 0) return -1;
        int end = at;
        while (end < rom.length && rom[end] != 0x57) end++; // the old text's `done`
        if (replacement.length > end - at + 1) return -1;
        System.arraycopy(replacement, 0, rom, at, replacement.length);
        return at;
    }

    /** TX_START, then strings in pret's charmap (letters, space, digits, . , ? ! :) and control bytes (Integer). */
    static byte[] text(Object... parts) {
        var out = new java.io.ByteArrayOutputStream();
        out.write(0x00);
        for (Object p : parts) {
            if (p instanceof Integer b) {
                out.write(b);
                continue;
            }
            for (char ch : ((String) p).toCharArray()) {
                out.write(ch >= 'A' && ch <= 'Z' ? 0x80 + ch - 'A' : ch >= 'a' && ch <= 'z' ? 0xA0 + ch - 'a'
                        : ch >= '0' && ch <= '9' ? 0xF6 + ch - '0' : ch == ' ' ? 0x7F : ch == '.' ? 0xE8 : ch == ',' ? 0xF4
                        : ch == '?' ? 0xE6 : ch == '!' ? 0xE7 : ch == ':' ? 0x9C : -1);
            }
        }
        return out.toByteArray();
    }

    private static int indexOf(byte[] hay, byte[] needle) {
        return indexOf(hay, needle, 0);
    }

    static int indexOf(byte[] hay, byte[] needle, int from) {
        outer:
        for (int i = from; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return i;
        }
        return -1;
    }

    /**
     * Crystal's Pokecenter2F_CheckGender and TimeCapsuleScript_CheckPlayerGender (maps/Pokecenter2F.asm, bank $64):
     * `checkflag ENGINE_PLAYER_IS_FEMALE` ($34, flag 99), `iftrue .Female`, where the receptionist says "We need to
     * change the look here..." and the player spins into Chris (ENGINE_KRIS_IN_CABLE_CLUB) for Gold/Silver's sake.
     * Each iftrue is pointed at the next command, so a girl walks in as herself (the sprite she picked, as everyone
     * else does); the way out checks ENGINE_KRIS_IN_CABLE_CLUB, never set now, and skips the spin back too.
     */
    static void keepLook(byte[] rom) {
        for (int i : new int[] {0x192B04, 0x192BC4}) {
            if ((rom[i] & 0xFF) != 0x34 || rom[i + 1] != 99 || rom[i + 2] != 0 || rom[i + 3] != 0x09) continue;
            int next = (i + 6) % 0x4000 + 0x4000;
            rom[i + 4] = (byte) next;
            rom[i + 5] = (byte) (next >> 8);
        }
    }

    private static void write(byte[] rom, Game game, int address, int x) {
        Layout at = game.at;
        Op op = at.op;
        int t = offset(game.tail), o = offset(address);
        var b = new java.io.ByteArrayOutputStream();
        b.write(rom, t, 7); // playsound SFX_WARP_TO, applymovement PLAYER, .DigOut
        int[][] mem = {{at.mapGroup, game.pc2f[0]}, {at.mapGroup + 1, game.pc2f[1]}, {at.mapGroup + 3, x},
                {at.mapGroup + 2, RECEPTIONIST_Y}, {at.defaultSpawnpoint, SPAWN_N_A}};
        for (int[] m : mem) {
            b.write(op.loadmem);
            b.write(m[0] & 0xFF);
            b.write(m[0] >> 8);
            b.write(m[1]);
        }
        b.write(rom, t + 14, 3); // loadvar VAR_MOVEMENT, PLAYER_NORMAL
        b.write(op.newloadmap);
        b.write(MAPSETUP_TELEPORT);
        b.write(rom, t + 19, 7); // playsound SFX_WARP_FROM, applymovement PLAYER, .DigReturn
        b.write(op.turnobject);
        b.write(PLAYER);
        b.write(UP);
        b.write(op.end);
        byte[] script = b.toByteArray();
        System.arraycopy(script, 0, rom, o, script.length);
    }

    private Optional<Game> load(String cartridgeId) {
        try {
            Optional<Game> game = game(Files.readAllBytes(cartridges.require(cartridgeId)));
            if (game.isEmpty()) log.info("No digging to a Pokémon Center in {}", cartridgeId);
            return game;
        } catch (IOException | RuntimeException e) {
            log.warn("No digging to a Pokémon Center for {}: {}", cartridgeId, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Gold, Silver or Crystal (English, unpatched) with the Dig script where pret has it, laid out as expected, and
     * free space for the two scripts; empty for any other ROM. The tail checked: playsound at 0, applymovement at 3 and 22,
     * loadvar at 14, newloadmap MAPSETUP_DOOR at 17, playsound at 19, end at 26.
     */
    static Optional<Game> game(byte[] rom) {
        Boolean crystal = PokemonGen2.crystal(rom);
        PokemonGen2 maps = crystal == null ? null : PokemonGen2.forRom(rom);
        int[] pc2f = maps == null ? null : maps.map("POKECENTER_2F");
        if (pc2f == null) return Optional.empty();
        Layout at = crystal ? CRYSTAL : GOLD_SILVER;
        Op op = at.op;
        for (int script : at.digScripts) {
            int o = offset(script);
            int[] expect = {op.waitbutton, op.closetext, op.playsound};
            boolean head = true;
            for (int i = 0; i < 3; i++) head &= (rom[o + i] & 0xFF) == expect[i];
            if (!head) continue;
            int t = o + 2;
            boolean tail = (rom[t + 3] & 0xFF) == op.applymovement && (rom[t + 14] & 0xFF) == op.loadvar
                    && (rom[t + 17] & 0xFF) == op.newloadmap && (rom[t + 18] & 0xFF) == MAPSETUP_DOOR
                    && (rom[t + 19] & 0xFF) == op.playsound && (rom[t + 22] & 0xFF) == op.applymovement
                    && (rom[t + 26] & 0xFF) == op.end;
            boolean free = true;
            for (int i = offset(TRADE_SCRIPT); i < offset(BATTLE_SCRIPT) + SCRIPT_SIZE; i++) free &= rom[i] == 0;
            if (tail && free) return Optional.of(new Game(at, maps, script + 2, pc2f));
        }
        return Optional.empty();
    }

    /**
     * A frame hook for a console (one each): while its cable is plugged in and its player stands upstairs in a
     * Pokémon Center, the receptionist's "Please wait..." waits about a minute for the friend instead of 8.5 s.
     * WaitForLinkedFriend (engine/link/link.asm) counts wLinkTimeoutFrames down from $02FF, one a frame, the low byte
     * first; halfway through its last 256 frames the high byte goes back to 2, at most WAIT_EXTENSIONS times per
     * wait (a fresh $02FF starts a new one). A browser player has to get through the dialog and the save first, and
     * one person playing both ends has to switch windows. The other link timeouts (the same variable, link only) only
     * get longer. The game is told by its ROM header; anything but Gold, Silver or Crystal is left alone.
     */
    public static Consumer<Bus> patientReceptionist(BooleanSupplier linked) {
        return new Consumer<>() {
            Boolean crystal;
            int[] pc2f;
            int extensions;

            @Override
            public void accept(Bus bus) {
                if (!linked.getAsBoolean()) return;
                if (crystal == null) {
                    crystal = crystal(bus);
                    if (crystal == null) {
                        crystal = Boolean.FALSE;
                        pc2f = new int[] {-1, -1}; // not a game we know: never matches
                        return;
                    }
                    String[][] ids = PokemonGen2.mapConstants(crystal);
                    for (int g = 1; g < ids.length && pc2f == null; g++) {
                        for (int n = 1; n < ids[g].length; n++) if ("POKECENTER_2F".equals(ids[g][n])) pc2f = new int[] {g, n};
                    }
                    if (pc2f == null) pc2f = new int[] {-1, -1};
                }
                Layout at = crystal ? CRYSTAL : GOLD_SILVER;
                int timeout = crystal ? CRYSTAL_LINK_TIMEOUT : GOLD_SILVER_LINK_TIMEOUT;
                int lo = u8(bus, timeout), hi = u8(bus, timeout + 1);
                if (hi == 2 && lo == 0xFF) extensions = 0;
                if (hi != 1 || lo != 0x80 || extensions >= WAIT_EXTENSIONS) return;
                if (bus.wramBank() != 1) return;
                if (u8(bus, at.mapGroup) != pc2f[0] || u8(bus, at.mapGroup + 1) != pc2f[1]) return;
                bus.setByte(timeout + 1, 2);
                extensions++;
            }
        };
    }

    /**
     * A frame hook: in the Trade Center and the Colosseum the friend object (the partner as the game draws them, on
     * the other chair) is made invisible (OBJECT_FLAGS1 bit INVISIBLE_F, constants/map_object_constants.asm) but still
     * stands there, so the chair stays taken; the partner's live ghost (Ghosts) is drawn on it instead. Object structs
     * from wPlayerStruct (pokecrystal11.sym D4D6, pokegold D1FD), OBJECT_LENGTH $28, NUM_OBJECT_STRUCTS 13.
     */
    public static Consumer<Bus> invisibleFriend() {
        return new Consumer<>() {
            Boolean crystal;
            int[][] rooms;

            @Override
            public void accept(Bus bus) {
                if (crystal == null) {
                    crystal = crystal(bus);
                    if (crystal == null) {
                        crystal = Boolean.FALSE;
                        rooms = new int[0][];
                        return;
                    }
                    String[][] ids = PokemonGen2.mapConstants(crystal);
                    var found = new ArrayList<int[]>();
                    for (int g = 1; g < ids.length; g++) {
                        for (int n = 1; n < ids[g].length; n++) {
                            if ("TRADE_CENTER".equals(ids[g][n]) || "COLOSSEUM".equals(ids[g][n])) found.add(new int[] {g, n});
                        }
                    }
                    rooms = found.toArray(new int[0][]);
                }
                if (rooms.length == 0) return;
                // The structs are in WRAM bank 1; Crystal often has another bank in between frames: look there anyway.
                int bank = bus.wramBank();
                if (bank != 1) bus.setByte(0xFF70, 1); // SVBK
                try {
                    hide(bus);
                } finally {
                    if (bank != 1) bus.setByte(0xFF70, bank);
                }
            }

            private void hide(Bus bus) {
                Layout at = crystal ? CRYSTAL : GOLD_SILVER;
                int group = u8(bus, at.mapGroup), number = u8(bus, at.mapGroup + 1);
                boolean inRoom = false;
                for (int[] r : rooms) inRoom |= r[0] == group && r[1] == number;
                if (!inRoom) return;
                int structs = crystal ? 0xD4D6 : 0xD1FD;
                for (int i = 1; i < 13; i++) {
                    int o = structs + i * 0x28;
                    if (u8(bus, o) == 0 || (u8(bus, o + 4) & 1) != 0) continue;
                    bus.setByte(o + 4, u8(bus, o + 4) | 1);
                    // The frame that spawned it already put it in the shadow OAM, which the next VBlank copies from
                    // the page in rDMA: take its sprites (OBJECT_SPRITE_TILE at 2, a walking sprite's 12 tiles) out.
                    int tile = u8(bus, o + 2), oam = u8(bus, 0xFF46) << 8;
                    if (oam < 0xC000 || oam > 0xDF00) continue;
                    for (int s = 0; s < 40; s++) {
                        int t = u8(bus, oam + 4 * s + 2);
                        if (t >= tile && t < tile + 12) bus.setByte(oam + 4 * s, 0); // Y 0: off screen
                    }
                }
            }
        };
    }

    /** Crystal (true), Gold or Silver (false) by the running cartridge's ROM header title; null for anything else. */
    static Boolean crystal(Bus bus) {
        byte[] title = new byte[15];
        for (int i = 0; i < 15; i++) title[i] = (byte) bus.getByte(0x134 + i);
        String t = new String(title, java.nio.charset.StandardCharsets.US_ASCII);
        return t.equals("PM_CRYSTAL\0BYTE") ? Boolean.TRUE
                : t.equals("POKEMON_GLDAAUE") || t.equals("POKEMON_SLVAAXE") ? Boolean.FALSE : null;
    }

    private static int offset(int address) {
        return DIG_BANK * 0x4000 + address - 0x4000;
    }

    private static int u8(Bus bus, int address) {
        return bus.getByte(address) & 0xFF;
    }
}

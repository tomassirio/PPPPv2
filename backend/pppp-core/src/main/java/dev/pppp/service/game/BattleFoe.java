package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.PartyMon;
import dev.pppp.service.PlayerConsoles;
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
 * The Pokémon the player is fighting (Gold, Silver, Crystal; wild and trainer battles, never link battles): species,
 * level, HP, status, held item, its five stats and DVs (with the hidden HP DV, Hidden Power and how good they are),
 * and its moves, read from wEnemyMon every frame while wBattleMode is set. Sent as BATTLE_FOE
 * {user, state battle|closed, wild, species, name, level, tier, types, item, hp, maxHp, status, shiny, stats [hp, atk,
 * def, spd, spcAtk, spcDef], dvs [hp, atk, def, spd, spc], dvTotal, stars, hiddenPower {type, power}, moves} when it
 * changes (a new foe, a hit, a move used) and once when the battle ends.
 */
@Service
public class BattleFoe {
    private static final Logger log = LoggerFactory.getLogger(BattleFoe.class);

    /** WRAM (pokecrystal11.sym, pokegold.sym = pokesilver.sym): wBattleMode, wOtherTrainerClass, wLinkMode, wEnemyMon. */
    record Layout(int battleMode, int trainerClass, int linkMode, int enemy) {}

    static final Layout CRYSTAL = new Layout(0xD22D, 0xD22F, 0xC2DC, 0xD206),
            GOLD_SILVER = new Layout(0xD116, 0xD118, 0xD042, 0xD0EF);
    /** battle_struct (macros/ram.asm): species, item, moves, DVs, PP, happiness, level, status, HP, max HP, stats, types. */
    static final int SPECIES = 0, ITEM = 1, MOVES = 2, DVS = 6, PP = 8, LEVEL = 0x0D, STATUS = 0x0E, HP = 0x10,
            MAX_HP = 0x12, STATS = 0x14, TYPES = 0x1E, SIZE = 0x20;
    /** Hidden Power's type by (Atk DV & 3) << 2 | (Def DV & 3) (engine/battle/hidden_power.asm). */
    static final String[] HIDDEN_POWER = {"fighting", "flying", "poison", "ground", "rock", "bug", "ghost", "steel",
            "fire", "water", "grass", "electric", "psychic", "ice", "dragon", "dark"};

    /** The battle struct as read, whether it is a wild battle; null bytes = the battle ended. */
    public record Reading(byte[] mon, boolean wild) {}

    private final ProgressTracker progress;
    private final ApplicationEventPublisher events;

    public BattleFoe(PlayerConsoles consoles, ProgressTracker progress, ApplicationEventPublisher events) {
        this.progress = progress;
        this.events = events;
        consoles.onFoe((userId, reading) -> Thread.ofVirtual().start(() -> send(userId, reading)));
    }

    private void send(String userId, Reading r) {
        try {
            PokemonGen2 game = progress.gen2(userId);
            if (game == null) return;
            events.publishEvent(new LiveEvent("BATTLE_FOE", r.mon() == null ? Map.of("user", userId, "state", "closed") : card(userId, game, r)));
        } catch (RuntimeException e) {
            log.warn("Could not tell {} about their foe", userId, e);
        }
    }

    static Map<String, Object> card(String userId, PokemonGen2 game, Reading r) {
        byte[] m = r.mon();
        int species = u8(m, SPECIES), atkDef = u8(m, DVS), spdSpc = u8(m, DVS + 1);
        int atk = atkDef >> 4, def = atkDef & 0xF, spd = spdSpc >> 4, spc = spdSpc & 0xF;
        int hpDv = (atk & 1) << 3 | (def & 1) << 2 | (spd & 1) << 1 | spc & 1, total = hpDv + atk + def + spd + spc;
        int pct = (total * 100 + 37) / 75;
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("user", userId);
        c.put("state", "battle");
        c.put("wild", r.wild());
        c.put("species", species);
        c.put("name", game.speciesName(species));
        c.put("level", u8(m, LEVEL));
        c.put("tier", PowerRating.tier(species));
        String t1 = PokemonGen2.typeName(u8(m, TYPES)), t2 = PokemonGen2.typeName(u8(m, TYPES + 1));
        c.put("types", t1.equals(t2) ? List.of(t1) : List.of(t1, t2));
        c.put("item", u8(m, ITEM) == 0 ? null : game.itemName(u8(m, ITEM)));
        c.put("hp", u16(m, HP));
        c.put("maxHp", u16(m, MAX_HP));
        c.put("status", PokemonGen2.status(u8(m, STATUS), u16(m, HP)));
        c.put("shiny", PokemonGen2.shiny(atkDef, spdSpc));
        List<Integer> stats = new ArrayList<>(List.of(u16(m, MAX_HP)));
        for (int i = 0; i < 5; i++) stats.add(u16(m, STATS + 2 * i));
        c.put("stats", stats);
        c.put("dvs", List.of(hpDv, atk, def, spd, spc));
        c.put("dvTotal", total);
        c.put("stars", pct >= 75 ? 3 : pct >= 55 ? 2 : pct >= 35 ? 1 : 0);
        int power = (5 * ((spc >> 3) + 2 * (spd >> 3) + 4 * (def >> 3) + 8 * (atk >> 3)) + (spc & 3)) / 2 + 31;
        c.put("hiddenPower", Map.of("type", HIDDEN_POWER[(atk & 3) << 2 | def & 3], "power", power));
        List<Map<String, Object>> moves = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int move = u8(m, MOVES + i);
            PartyMon.Detail.MoveInfo info = game.moveInfo(move, u8(m, PP + i));
            if (info == null) continue;
            Map<String, Object> mv = new LinkedHashMap<>();
            mv.put("name", game.moveName(move));
            mv.put("type", game.moveType(move));
            mv.put("category", info.category());
            mv.put("power", info.power());
            mv.put("accuracy", info.accuracy());
            mv.put("pp", info.pp());
            mv.put("maxPp", info.maxPp());
            mv.put("description", info.description());
            moves.add(mv);
        }
        c.put("moves", moves);
        return c;
    }

    /** A frame hook (emulator thread: out must hand off): the foe whenever its struct changes, and the battle's end. */
    public static Consumer<Bus> hook(Consumer<Reading> out) {
        return new Consumer<>() {
            Boolean crystal;
            boolean off;
            byte[] last;

            @Override
            public void accept(Bus bus) {
                if (crystal == null) {
                    crystal = PokecenterDig.crystal(bus);
                    off = crystal == null; // not Gold, Silver or Crystal: never look
                }
                if (off) return;
                Layout at = crystal ? CRYSTAL : GOLD_SILVER;
                if (bus.wramBank() != 1) return; // wEnemyMon is in bank 1: wait for a frame that has it in
                boolean battle = (bus.getByte(at.battleMode()) & 0xFF) != 0 && (bus.getByte(at.linkMode()) & 0xFF) == 0;
                if (!battle) {
                    if (last != null) {
                        last = null;
                        out.accept(new Reading(null, false));
                    }
                    return;
                }
                byte[] mon = new byte[SIZE];
                for (int i = 0; i < SIZE; i++) mon[i] = (byte) bus.getByte(at.enemy() + i);
                int species = mon[SPECIES] & 0xFF;
                if (species < 1 || species > 251 || Arrays.equals(mon, last)) return; // not sent out yet, or as before
                last = mon;
                out.accept(new Reading(mon, (bus.getByte(at.trainerClass()) & 0xFF) == 0));
            }
        };
    }

    private static int u8(byte[] m, int i) {
        return m[i] & 0xFF;
    }

    private static int u16(byte[] m, int i) {
        return (m[i] & 0xFF) << 8 | m[i + 1] & 0xFF;
    }
}

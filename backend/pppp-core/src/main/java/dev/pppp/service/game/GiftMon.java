package dev.pppp.service.game;

import dev.pppp.emulator.Bus;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Event Pokémon as Mystery Gifts (MysteryGifts): the ones Gen 2 gave out with fixed movesets, built as the game builds a
 * party member (pret macros/ram.asm party_struct, 48 bytes) and added to the end of the party in WRAM: species list,
 * struct, OT name ("AAAA", ID 1: like any traded Pokémon it obeys up to the level the player's badges allow) and
 * nickname (the species' name), and marked seen and caught in the Pokédex. Stats by Gen 2's formula with no stat exp;
 * exp from the species' growth rate; happiness 70 (an egg: the species' step cycles). Into a party with room, or
 * straight into a PC box (box: MysteryGifts, when the party is full).
 */
final class GiftMon {
    private GiftMon() {}

    /** species, level, moves (as the ROM names them), an egg, shiny. */
    record Spec(String species, int level, List<String> moves, boolean egg, boolean shiny) {}

    /** Crystal's Odd Egg (data/events/odd_eggs.asm): a baby knowing Dizzy Punch; percent chances, the shiny ones after. */
    private static final Object[][] ODD_EGGS = {
            {"Pichu", 8, 1, List.of("ThunderShock", "Charm", "Dizzy Punch")},
            {"Cleffa", 16, 3, List.of("Pound", "Charm", "Dizzy Punch")},
            {"Igglybuff", 16, 3, List.of("Sing", "Charm", "Dizzy Punch")},
            {"Smoochum", 14, 2, List.of("Pound", "Lick", "Dizzy Punch")},
            {"Magby", 10, 2, List.of("Ember", "Dizzy Punch")},
            {"Elekid", 12, 2, List.of("Quick Attack", "Leer", "Dizzy Punch")},
            {"Tyrogue", 10, 1, List.of("Tackle", "Dizzy Punch")}};

    /** One roll of the Odd Egg, as Crystal's odds have it (100 in all). */
    @SuppressWarnings("unchecked")
    static Spec oddEgg(Random random) {
        int roll = random.nextInt(100);
        for (Object[] e : ODD_EGGS) {
            int normal = (int) e[1], shiny = (int) e[2];
            if (roll < normal) return new Spec((String) e[0], 5, (List<String>) e[3], true, false);
            roll -= normal;
            if (roll < shiny) return new Spec((String) e[0], 5, (List<String>) e[3], true, true);
            roll -= shiny;
        }
        throw new IllegalStateException("odds do not add up to 100");
    }

    private static final int PARTY_LENGTH = 6, MON = 48, NAME = 11, EGG = 0xFD, END = 0xFF, NAME_END = 0x50,
            BASE_HAPPINESS = 70, BASE_EGG_STEPS = 15, BASE_GROWTH_RATE = 22, DEX_BYTES = 32, AAAA_ID = 1,
            BOXES = 14, BOX_LENGTH = 20, BOX_MON = 32, BOX_SIZE = 0x450, // the box macro (PokemonGen2.sram)
            RAMG = 0x0000, RAMB = 0x4000, SRAM_ENABLE = 0x0A, SRAM_DISABLE = 0x00,
            S_PLAYER_ID = 0xA009; // sPlayerData, a copy of wPlayerData, which starts with wPlayerID
    private static final int[] SHINY_ATTACK = {2, 3, 6, 7, 10, 11, 14, 15};
    private static final byte[] AAAA = {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, NAME_END},
            EGG_NAME = {(byte) 0x84, (byte) 0x86, (byte) 0x86, NAME_END};

    /** Six in the party: an event Pokémon goes to a PC box. */
    static boolean partyFull(Bus bus, PokemonGen2 game) {
        return bus.getByte(game.partyCount()) >= PARTY_LENGTH;
    }

    /**
     * Adds the Pokémon to the party; false (nothing written) when the party is full, the list does not look like one,
     * or this ROM lacks the species or a move.
     */
    static boolean add(Bus bus, PokemonGen2 game, Spec spec, Random random) {
        Raw raw = build(game, spec, random);
        return raw != null && put(bus, game, raw, spec.egg());
    }

    /** The Pokémon's bytes, its DVs rolled; null when this ROM lacks the species or a move. */
    private static Raw build(PokemonGen2 game, Spec spec, Random random) {
        int species = game.speciesId(spec.species());
        int[] moves = spec.moves().stream().mapToInt(game::moveId).toArray();
        if (species == 0 || moves.length > 4 || Arrays.stream(moves).anyMatch(m -> m == 0)) return null;
        byte[] base = game.baseData(species);
        if ((base[0] & 0xFF) != species) return null;

        int atk, def, spd, spc;
        if (spec.shiny()) {
            atk = SHINY_ATTACK[random.nextInt(SHINY_ATTACK.length)];
            def = spd = spc = 10;
        } else {
            atk = random.nextInt(16);
            def = random.nextInt(16);
            spd = random.nextInt(16);
            spc = random.nextInt(16);
        }
        int hpDv = (atk & 1) << 3 | (def & 1) << 2 | (spd & 1) << 1 | spc & 1, level = spec.level();
        int[] dvs = {hpDv, atk, def, spd, spc, spc}; // HP, Atk, Def, Spd, SpAtk, SpDef (one Special DV)
        int[] stats = new int[6];
        for (int i = 0; i < 6; i++) {
            stats[i] = ((base[1 + i] & 0xFF) + dvs[i]) * 2 * level / 100 + (i == 0 ? level + 10 : 5); // BASE_STATS order
        }

        byte[] mon = new byte[MON];
        mon[0] = (byte) species;
        for (int i = 0; i < moves.length; i++) {
            mon[2 + i] = (byte) moves[i];
            mon[23 + i] = (byte) game.movePp(moves[i]);
        }
        mon[6] = (byte) (AAAA_ID >> 8);
        mon[7] = (byte) AAAA_ID;
        int exp = exp(base[BASE_GROWTH_RATE] & 0xFF, level);
        mon[8] = (byte) (exp >> 16);
        mon[9] = (byte) (exp >> 8);
        mon[10] = (byte) exp;
        mon[21] = (byte) (atk << 4 | def);
        mon[22] = (byte) (spd << 4 | spc);
        mon[27] = spec.egg() ? base[BASE_EGG_STEPS] : (byte) BASE_HAPPINESS;
        mon[31] = (byte) level;
        mon[34] = (byte) (stats[0] >> 8); // HP = max HP
        mon[35] = (byte) stats[0];
        for (int i = 0; i < 6; i++) {
            mon[36 + i * 2] = (byte) (stats[i] >> 8);
            mon[37 + i * 2] = (byte) stats[i];
        }
        return new Raw(mon, AAAA, spec.egg() ? EGG_NAME : named(game.rawName(species)));
    }

    /**
     * Puts the Pokémon at the end of the first PC box with room; the box's number (1-14), or 0 (nothing written) when
     * every box is full, the game was never saved (its first save empties the boxes) or the ROM lacks it. Boxes live in
     * save RAM only, so call it as TradeSave: while the player is free in the overworld. The box in use is worked on as
     * sBox, which the game copies over its sBoxN when it saves and reads back from it on Continue: it goes into both,
     * so neither saving nor a Reset loses it. Caught in the Pokédex, in WRAM and in the save. No checksum covers boxes.
     */
    static int box(Bus bus, PokemonGen2 game, Spec spec, Random random) {
        Raw raw = build(game, spec, random);
        if (raw == null || !TradeSave.saved(bus, game)) return 0;
        int current = game.currentBox(bus), into = 0;
        bus.setByte(RAMG, SRAM_ENABLE);
        try {
            bus.setByte(RAMB, 1);
            for (int i = 0; i < 2; i++) { // another player's save: a new game not saved over it yet
                if (bus.getByte(S_PLAYER_ID + i) != bus.getByte(game.ramStart() + i)) return 0;
            }
            for (int n = 0; n < BOXES && into == 0; n++) {
                int bank = 2 + n / 7, stored = 0xA000 + n % 7 * BOX_SIZE;
                if (!room(bus, bank, stored) || n == current && !room(bus, 1, game.activeBox())) continue;
                box(bus, bank, stored, raw, spec.egg());
                if (n == current) box(bus, 1, game.activeBox(), raw, spec.egg());
                into = n + 1;
            }
        } finally {
            bus.setByte(RAMG, SRAM_DISABLE);
        }
        if (into > 0 && !spec.egg()) {
            int species = raw.mon()[0] & 0xFF;
            caught(bus, game, species);
            TradeSave.save(bus, game, saved -> {
                caught(saved, game, species);
                return true;
            });
        }
        return into;
    }

    /** Whether the box (a count, its species ending in -1) is well-formed and not full. */
    private static boolean room(Bus bus, int bank, int box) {
        bus.setByte(RAMB, bank);
        int count = bus.getByte(box);
        return count < BOX_LENGTH && bus.getByte(box + 1 + count) == END;
    }

    /** Appends to a box: species list, box_struct (a party_struct's first 32 bytes), OT name, nickname. */
    private static void box(Bus bus, int bank, int box, Raw raw, boolean egg) {
        bus.setByte(RAMB, bank);
        int count = bus.getByte(box), mons = box + 1 + BOX_LENGTH + 1, ot = mons + BOX_LENGTH * BOX_MON, nick = ot + BOX_LENGTH * NAME;
        for (int i = 0; i < BOX_MON; i++) bus.setByte(mons + count * BOX_MON + i, raw.mon()[i] & 0xFF);
        write(bus, ot + count * NAME, raw.ot());
        write(bus, nick + count * NAME, raw.nick());
        bus.setByte(box + 1 + count, egg ? EGG : raw.mon()[0] & 0xFF);
        bus.setByte(box + 2 + count, END);
        bus.setByte(box, count + 1);
    }

    /** Marks a species seen and caught. */
    private static void caught(Bus bus, PokemonGen2 game, int species) {
        int bit = species - 1, caught = game.dexCaught();
        for (int flags : new int[] {caught, caught + DEX_BYTES}) bus.setByte(flags + bit / 8, bus.getByte(flags + bit / 8) | 1 << bit % 8);
    }

    /** A party member's bytes as the game keeps them: party_struct (48), OT name and nickname (11 each). */
    record Raw(byte[] mon, byte[] ot, byte[] nick) {}

    /** The bytes of a party slot, or null past the party. */
    static Raw read(Bus bus, PokemonGen2 game, int slot) {
        int p = game.partyCount(), count = bus.getByte(p);
        if (slot < 0 || slot >= count || count > PARTY_LENGTH) return null;
        int mons = p + 1 + PARTY_LENGTH + 1, ot = mons + PARTY_LENGTH * MON, nick = ot + PARTY_LENGTH * NAME;
        return new Raw(bytes(bus, mons + slot * MON, MON), bytes(bus, ot + slot * NAME, NAME), bytes(bus, nick + slot * NAME, NAME));
    }

    /** Whether the slot holds an egg (the species list has EGG for it). */
    static boolean egg(Bus bus, PokemonGen2 game, int slot) {
        return bus.getByte(game.partyCount() + 1 + slot) == EGG;
    }

    /** Takes a member out of the party, the ones after it moving up (as RemoveMonFromParty). */
    static void remove(Bus bus, PokemonGen2 game, int slot) {
        int p = game.partyCount(), count = bus.getByte(p);
        int mons = p + 1 + PARTY_LENGTH + 1, ot = mons + PARTY_LENGTH * MON, nick = ot + PARTY_LENGTH * NAME;
        for (int i = slot; i < count - 1; i++) {
            bus.setByte(p + 1 + i, bus.getByte(p + 2 + i));
            copy(bus, mons + (i + 1) * MON, mons + i * MON, MON);
            copy(bus, ot + (i + 1) * NAME, ot + i * NAME, NAME);
            copy(bus, nick + (i + 1) * NAME, nick + i * NAME, NAME);
        }
        bus.setByte(p + count, END);
        bus.setByte(p, count - 1);
    }

    /** Adds a traded Pokémon's bytes to the end of the party, marked seen and caught; false when the party is full. */
    static boolean put(Bus bus, PokemonGen2 game, Raw raw) {
        return put(bus, game, raw, false);
    }

    private static boolean put(Bus bus, PokemonGen2 game, Raw raw, boolean egg) {
        int p = game.partyCount(), count = bus.getByte(p);
        if (count >= PARTY_LENGTH || bus.getByte(p + 1 + count) != END) return false;
        int species = raw.mon()[0] & 0xFF;
        int mons = p + 1 + PARTY_LENGTH + 1, ot = mons + PARTY_LENGTH * MON, nick = ot + PARTY_LENGTH * NAME;
        for (int i = 0; i < MON; i++) bus.setByte(mons + count * MON + i, raw.mon()[i] & 0xFF);
        write(bus, ot + count * NAME, raw.ot());
        write(bus, nick + count * NAME, raw.nick());
        bus.setByte(p + 1 + count, egg ? EGG : species);
        bus.setByte(p + 2 + count, END);
        bus.setByte(p, count + 1);
        if (!egg) caught(bus, game, species);
        return true;
    }

    /** Evolve when traded (pret data/pokemon/evos_attacks.asm EVOLVE_TRADE): species, into, the item it holds (null: any but an Everstone). */
    private static final Object[][] TRADE_EVOLUTIONS = {{64, 65, null}, {67, 68, null}, {75, 76, null}, {93, 94, null},
            {95, 208, "Metal Coat"}, {123, 212, "Metal Coat"}, {117, 230, "Dragon Scale"}, {61, 186, "King's Rock"},
            {79, 199, "King's Rock"}, {137, 233, "Up-Grade"}};

    /**
     * The Pokémon as it arrives from a trade in this game: evolved when its species does so by trade (the item it
     * needed used up), stats recalculated, a nickname that was the species' name renamed; a held item this ROM does
     * not have dropped. The same bytes otherwise.
     */
    static Raw arrive(PokemonGen2 game, Raw raw) {
        byte[] mon = raw.mon().clone(), nick = raw.nick();
        String held = game.itemName(mon[1] & 0xFF);
        if (mon[1] != 0 && (held == null || held.equalsIgnoreCase("Teru-Sama"))) mon[1] = 0;
        int species = mon[0] & 0xFF, item = mon[1] & 0xFF, into = 0;
        for (Object[] e : TRADE_EVOLUTIONS) {
            if ((int) e[0] != species) continue;
            if (e[2] == null ? item != game.itemId("Everstone") : item == game.itemId((String) e[2])) {
                into = (int) e[1];
                if (e[2] != null) mon[1] = 0;
            }
        }
        if (into == 0) return new Raw(mon, raw.ot(), nick);
        mon[0] = (byte) into;
        stats(game, mon);
        byte[] was = game.rawName(species); // the game's nickname check: the text up to "@"
        if (PokemonRed.text(nick, 0, NAME).equals(PokemonRed.text(was, 0, was.length))) nick = named(game.rawName(into));
        return new Raw(mon, raw.ot(), nick);
    }

    /** Recalculates a party_struct's stats for its species and level (Gen 2's formula with its DVs and stat exp); HP moves with max HP. */
    static void stats(PokemonGen2 game, byte[] mon) {
        int level = mon[31] & 0xFF, atk = (mon[21] & 0xFF) >> 4, def = mon[21] & 0xF, spd = (mon[22] & 0xFF) >> 4, spc = mon[22] & 0xF;
        byte[] base = game.baseData(mon[0] & 0xFF);
        int[] dvs = {(atk & 1) << 3 | (def & 1) << 2 | (spd & 1) << 1 | spc & 1, atk, def, spd, spc, spc}, exp = {0, 1, 2, 3, 4, 4};
        int oldMax = u16(mon, 36);
        for (int i = 0; i < 6; i++) {
            int statExp = u16(mon, 11 + exp[i] * 2), root = (int) Math.ceil(Math.sqrt(statExp));
            int v = (((base[1 + i] & 0xFF) + dvs[i]) * 2 + Math.min(255, root) / 4) * level / 100 + (i == 0 ? level + 10 : 5);
            mon[36 + i * 2] = (byte) (v >> 8);
            mon[37 + i * 2] = (byte) v;
        }
        int hp = u16(mon, 34);
        if (hp > 0) {
            hp = Math.max(1, hp + u16(mon, 36) - oldMax);
            mon[34] = (byte) (hp >> 8);
            mon[35] = (byte) hp;
        }
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xFF) << 8 | b[at + 1] & 0xFF;
    }

    private static byte[] bytes(Bus bus, int at, int n) {
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) out[i] = (byte) bus.getByte(at + i);
        return out;
    }

    private static void copy(Bus bus, int from, int to, int n) {
        for (int i = 0; i < n; i++) bus.setByte(to + i, bus.getByte(from + i));
    }

    /** Exp at a level, by growth rate (pret engine/pokemon/experience.asm GrowthRates, n = level). */
    static int exp(int growth, int n) {
        int n3 = n * n * n, n2 = n * n;
        return Math.max(0, switch (growth) {
            case 1 -> 3 * n3 / 4 + 10 * n2 - 30; // slightly fast
            case 2 -> 3 * n3 / 4 + 20 * n2 - 70; // slightly slow
            case 3 -> 6 * n3 / 5 - 15 * n2 + 100 * n - 140; // medium slow
            case 4 -> 4 * n3 / 5; // fast
            case 5 -> 5 * n3 / 4; // slow
            default -> n3; // medium fast
        });
    }

    private static byte[] named(byte[] raw) {
        byte[] out = Arrays.copyOf(raw, NAME);
        out[NAME - 1] = NAME_END;
        return out;
    }

    private static void write(Bus bus, int at, byte[] text) {
        for (int i = 0; i < NAME; i++) bus.setByte(at + i, i < text.length ? text[i] & 0xFF : NAME_END);
    }
}

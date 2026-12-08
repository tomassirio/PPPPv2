package dev.pppp.model;

import dev.pppp.service.game.PowerRating;
import java.util.List;

/**
 * A party member as the Pib profile shows it (Gen 2, read from RAM, names from the ROM). name: the species name
 * ("Feraligatr"; "Egg" for an egg, whose species is what will hatch); nickname: null when the player kept the
 * species name; status: null, "PSN", "PAR", "SLP", "BRN", "FRZ" or "FNT" (HP 0); item: the held item's name or
 * null; moves: the known moves' names; types: lower case ("water"); moveTypes: each move's type, lower case, in
 * the order of moves (null in data stored before it existed); tier: the species' Power Rating tier (PowerRating#tier),
 * always from the species, also for data stored before it existed; detail: this Pokémon's stats, training and
 * quality (null for an egg and in data stored before it existed).
 */
public record PartyMon(int species, String name, String nickname, int level, int hp, int maxHp, String status,
                       String item, List<String> moves, boolean shiny, boolean egg, List<String> types,
                       List<String> moveTypes, String tier, Detail detail) {
    public PartyMon {
        tier = egg ? null : PowerRating.tier(species);
    }

    /** Without the detail (tests, older callers). */
    public PartyMon(int species, String name, String nickname, int level, int hp, int maxHp, String status,
                    String item, List<String> moves, boolean shiny, boolean egg, List<String> types,
                    List<String> moveTypes, String tier) {
        this(species, name, nickname, level, hp, maxHp, status, item, moves, shiny, egg, types, moveTypes, tier, null);
    }

    /**
     * One Pokémon beyond its species (pret party_struct). stats: HP, Attack, Defense, Speed, Sp. Atk, Sp. Def as the
     * game computed them; statExp: HP, Attack, Defense, Speed, Special (Gen 2's EVs: 0-65535 each, earned by
     * battling); dvs: HP, Attack, Defense, Speed, Special (0-15, fixed at birth; HP is made of the other four's low
     * bits); happiness: friendship 0-255; pokerus: null, "infected" or "cured"; quality 0-100 and stars 0-3: how good
     * this one is next to others of its species ({@link #of}); moves: each known move's numbers, in the order of
     * PartyMon's moves; hiddenPower: its Hidden Power, only on the owner's own profile ({@link #withHiddenPower}), else
     * null (never stored).
     */
    public record Detail(List<Integer> stats, List<Integer> statExp, List<Integer> dvs, int happiness, String pokerus,
                         int quality, int stars, List<MoveInfo> moves, HiddenPower hiddenPower) {
        /**
         * The quality: DVs count 60 (their sum out of 75), Stat Exp 40 (each stat's ceil(sqrt), what the stat
         * formula adds, out of 255, summed out of 1275). Level stays out: the card shows it. Stars at 35, 55, 75:
         * average DVs fresh from the grass are none, the same trained a while one, perfect DVs untrained two, great
         * DVs well trained three.
         */
        public static Detail of(List<Integer> stats, List<Integer> statExp, List<Integer> dvs, int happiness,
                                String pokerus, List<MoveInfo> moves) {
            int dv = dvs.stream().mapToInt(Integer::intValue).sum();
            int exp = statExp.stream().mapToInt(e -> Math.min(255, (int) Math.ceil(Math.sqrt(e)))).sum();
            int quality = (dv * 60 + 37) / 75 + (exp * 40 + 637) / 1275;
            int stars = quality >= 75 ? 3 : quality >= 55 ? 2 : quality >= 35 ? 1 : 0;
            return new Detail(stats, statExp, dvs, happiness, pokerus, quality, stars, moves, null);
        }

        /**
         * A known move (data/moves/moves.asm, descriptions.asm): category "physical", "special" (Gen 2: by the
         * move's type) or "status" (no power); power null for status moves; accuracy in percent; pp left and maxPp
         * with its PP Ups; description as the game's Pokédex-style text, its two lines joined.
         */
        public record MoveInfo(String category, Integer power, int accuracy, int pp, int maxPp, String description) {}

        /** This one with its Hidden Power, for its owner's eyes. */
        public Detail withHiddenPower() {
            return new Detail(stats, statExp, dvs, happiness, pokerus, quality, stars, moves,
                    HiddenPower.of(dvs.get(1), dvs.get(2), dvs.get(3), dvs.get(4)));
        }

        /** Hidden Power's type (lower case) and power 31-70, from the DVs (engine/battle/hidden_power.asm). */
        public record HiddenPower(String type, int power) {
            static final String[] TYPES = {"fighting", "flying", "poison", "ground", "rock", "bug", "ghost", "steel",
                    "fire", "water", "grass", "electric", "psychic", "ice", "dragon", "dark"};

            /** Type by (Atk DV & 3) << 2 | (Def DV & 3); power from each DV's top bit and the Special DV's low two. */
            public static HiddenPower of(int atk, int def, int spd, int spc) {
                int power = (5 * ((spc >> 3) + 2 * (spd >> 3) + 4 * (def >> 3) + 8 * (atk >> 3)) + (spc & 3)) / 2 + 31;
                return new HiddenPower(TYPES[(atk & 3) << 2 | def & 3], power);
            }
        }

        /** The Pokérus byte: strain in the high nybble, days left in the low one (0 with a strain: cured). */
        public static String pokerus(int b) {
            return b == 0 ? null : (b & 0x0F) == 0 ? "cured" : "infected";
        }
    }

    /** Without the tier (it follows from the species). */
    public PartyMon(int species, String name, String nickname, int level, int hp, int maxHp, String status,
                    String item, List<String> moves, boolean shiny, boolean egg, List<String> types,
                    List<String> moveTypes) {
        this(species, name, nickname, level, hp, maxHp, status, item, moves, shiny, egg, types, moveTypes, null, null);
    }

    /** Without the moves' types (tests, older callers). */
    public PartyMon(int species, String name, String nickname, int level, int hp, int maxHp, String status,
                    String item, List<String> moves, boolean shiny, boolean egg, List<String> types) {
        this(species, name, nickname, level, hp, maxHp, status, item, moves, shiny, egg, types, null, null, null);
    }
}

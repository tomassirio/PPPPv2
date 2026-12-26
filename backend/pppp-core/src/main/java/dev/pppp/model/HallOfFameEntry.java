package dev.pppp.model;

import java.util.List;

/**
 * One win on the Hall of Fame page (GET /api/v1/hall-of-fame). kind: ELITE_FOUR (the game's own Hall of Fame entry,
 * from the battery save's sHallOfFame; number is wHallOfFameCount at that win) or RED (Mt. Silver; number counts
 * the player's wins there, oldest 1) or AAAA_PLUS (Mt. Silver's AAAA+, counted apart; reward: the Pokémon that win
 * paid out and rewardDex its Pokédex number, null past AaaaPlus.REWARDS or for the other kinds). at: epoch ms, 0 when the win predates the records.
 * team: in party order.
 */
public record HallOfFameEntry(String user, String kind, int number, long at, List<Mon> team, String reward,
                              Integer rewardDex) {
    public static final String ELITE_FOUR = "ELITE_FOUR", RED = "RED", AAAA_PLUS = "AAAA_PLUS", AAAA_PLUS_PLUS = "AAAA_PLUS_PLUS";

    public HallOfFameEntry(String user, String kind, int number, long at, List<Mon> team) {
        this(user, kind, number, at, team, null, null);
    }

    /** nickname: null when the player kept the species name (as PartyMon's). */
    public record Mon(int species, String name, String nickname, int level, boolean shiny) {
        public static Mon of(PartyMon m) {
            return new Mon(m.species(), m.name(), m.nickname(), m.level(), m.shiny());
        }
    }
}

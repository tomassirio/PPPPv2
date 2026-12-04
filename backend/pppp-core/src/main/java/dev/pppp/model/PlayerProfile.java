package dev.pppp.model;

import java.util.List;

/**
 * GET /players/{userId}/profile. achievements: the whole catalogue for this player; progress/goal for the ones that
 * count up (Achievements.progress, stored as pibs:trainer field "counts" at each confirmed reading), else null. A locked
 * legendary is hidden: name and description null (Achievement#seenBy). share: the percent of players on the scoreboard
 * who have it (one decimal). stats: trades received over the link cable
 * and the save's link battle record. recent: their newest activity feed entries (the PROGRESS events), max 10.
 * pin: where they are on the Pokégear town map (the location's hover), null when unknown. reign: their longest run at
 * #1 on the scoreboard (the one going on now included), null when they have never been first.
 */
public record PlayerProfile(ScoreRow row, List<PartyMon> party, List<Entry> achievements, Stats stats,
                            List<ScoreEvent> recent, MapPin pin, Reign reign) {
    public record Entry(String id, String category, String name, String description, int points, String rarity,
                        boolean hidden, boolean unlocked, Integer progress, Integer goal, double share) {}

    /** partners: user ids of every Pib they have linked with. */
    public record Stats(int caught, int seen, String playTime, int trades, int linkWins, int linkLosses,
                        List<String> partners) {}
}

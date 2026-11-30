package dev.pppp.model;

import java.util.List;

/**
 * A badge's Gym Leader as the player's own cartridge has them (GET /players/{userId}/leaders): badge as the profile
 * names it ("Zephyr"), region, leader (the ROM's spelling), gym, type, trainerClass (its picture:
 * /players/{userId}/leaders/{trainerClass}.png) and the team of the first battle with them. Not beaten yet: leader and
 * type null, trainerClass -1, no team.
 */
public record GymLeader(String badge, String region, String leader, String gym, String type, int trainerClass,
                        List<Mon> team) {
    /** species = Pokédex number; item and moves only where the ROM gives them (else null / empty). */
    public record Mon(int species, String name, int level, String item, List<String> moves) {}
}

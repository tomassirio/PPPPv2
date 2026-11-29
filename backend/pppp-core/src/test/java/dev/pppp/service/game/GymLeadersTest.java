package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.model.GymLeader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The 16 Gym Leaders' teams and pictures, read from data/'s ROMs (skipped without them). */
class GymLeadersTest {
    @ParameterizedTest(allowZeroInvocations = true)
    @ValueSource(strings = {"pokemon-crystal-version-usa-europe-rev-1", "pokemon-gold-version-usa-europe-sgb-enhanced-gb-compatible",
            "pokemon-silver-version-usa-europe-sgb-enhanced-gb-compatible"})
    void everyBadgeHasItsLeaderAndTeam(String cart) throws Exception {
        Path rom = Path.of("../../data/roms/" + cart + ".gbc");
        assumeTrue(Files.exists(rom), "no " + cart);
        PokemonGen2 game = PokemonGen2.forRom(Files.readAllBytes(rom));
        var leaders = game.leaders();
        assertThat(leaders).hasSize(16).allSatisfy(l -> assertThat(l.team()).isNotEmpty());
        assertThat(leaders).extracting(GymLeader::leader).contains("Falkner", "Whitney", "Clair", "Brock", "Blue");
        GymLeader falkner = leaders.getFirst();
        assertThat(falkner.team()).extracting(GymLeader.Mon::species, GymLeader.Mon::level).containsExactly(
                org.assertj.core.groups.Tuple.tuple(16, 7), org.assertj.core.groups.Tuple.tuple(17, 9)); // Pidgey, Pidgeotto
        assertThat(leaders.get(2).team()).anyMatch(m -> m.species() == 241 && m.level() == 20); // Whitney's Miltank
        assertThat(leaders.get(15).team()).hasSize(6); // Blue
        assertThat(falkner.team().getFirst().moves()).isNotEmpty(); // leaders know their moves
        for (GymLeader l : leaders) assertThat(game.trainerPic(l.trainerClass())).as(l.leader()).isNotNull();
    }
}

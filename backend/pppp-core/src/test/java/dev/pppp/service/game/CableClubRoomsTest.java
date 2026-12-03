package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Button;
import dev.pppp.emulator.EmulatorHost;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The Trade Center as the Mobile Trade Room and the Colosseum as the Battle Tower's battle room, on data/'s Crystal
 * (skipped without it): a parked game warped into each draws it (target/cable-club-*.png for a look by eye).
 */
class CableClubRoomsTest {
    private static final Path DATA = Path.of("../../data");
    private static final String CRYSTAL = "pokemon-crystal-version-usa-europe-rev-1", GOLD = "pokemon-gold-version-usa-europe-sgb-enhanced-gb-compatible";

    @Test
    void goldIsLeftAlone() throws Exception {
        Path rom = DATA.resolve("roms/" + GOLD + ".gbc");
        assumeTrue(Files.exists(rom), "no Gold in data/");
        byte[] bytes = Files.readAllBytes(rom);
        assertThat(CableClubRooms.patch(bytes)).isSameAs(bytes);
    }

    @Test
    void crystalWalksIntoTheNewRooms() throws Exception {
        Path rom = DATA.resolve("roms/" + CRYSTAL + ".gbc"), state = DATA.resolve("saves/linktest@local/" + CRYSTAL + ".state");
        assumeTrue(Files.exists(rom) && Files.exists(state), "no parked Crystal in data/");
        byte[] original = Files.readAllBytes(rom);
        assertThat(CableClubRooms.patch(original)).isNotSameAs(original);
        var game = PokecenterDig.game(original).orElseThrow();
        Path sav = Files.createTempDirectory("rooms").resolve("game.sav");
        Files.copy(state.resolveSibling(CRYSTAL + ".sav"), sav);
        EmulatorHost host = new EmulatorHost();
        host.insert("game", rom, sav, r -> CableClubRooms.patch(PokecenterDig.patch(r)));
        host.powerOn();
        int[][] last = new int[1][];
        host.onFrame(px -> last[0] = px.clone());
        try {
            host.setSpeed(4);
            for (String[] r : new String[][] {{"TRADE_CENTER", "4"}, {"COLOSSEUM", "3"}}) {
                host.loadState(Files.readAllBytes(state)); // a link room is no place to teleport from
                host.press(Button.WAIT, 10, 0);
                String why = "not tried";
                for (int i = 0; i < 120 && why != null; i++) {
                    why = host.withBus(bus -> PokecenterDig.teleport(game, bus, game.maps().map(r[0]), Integer.parseInt(r[1]), 6));
                    if (why != null) host.press(Button.B, 6, 30);
                }
                assertThat(why).as(r[0]).isNull();
                Thread.sleep(3000);
                int[] at = host.withBus(bus -> new int[] {bus.getByte(game.at().mapGroup()), bus.getByte(game.at().mapGroup() + 1)});
                assertThat(game.maps().mapId(at[0], at[1])).isEqualTo(r[0]);
                var img = new BufferedImage(160, 144, BufferedImage.TYPE_INT_RGB);
                img.setRGB(0, 0, 160, 144, last[0], 0, 160);
                ImageIO.write(img, "png", new File("target/cable-club-" + r[0] + ".png"));
                host.press(Button.UP, 6, 20); // walk up: the table stops them a step below it, the floor is free
            }
        } finally {
            host.shutdown();
        }
    }
}

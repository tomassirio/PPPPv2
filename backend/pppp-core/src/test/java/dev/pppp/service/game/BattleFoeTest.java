package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.pppp.emulator.Bus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** BattleFoe's frame hook on a fake bus, and its card on the real Crystal ROM in data/roms (skipped without it). */
class BattleFoeTest {
    private static final Path CRYSTAL = Path.of("../../data/roms/pokemon-crystal-version-usa-europe-rev-1.gbc");

    @Test
    void hookSendsTheFoeAsItChangesAndTheEnd() {
        byte[] mem = new byte[0x10000];
        byte[] title = "PM_CRYSTAL\0BYTE".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(title, 0, mem, 0x134, title.length);
        mem[0xFF4D] = (byte) 0xFF; // DMG mode: WRAM bank 1
        Bus bus = new Bus() {
            public int getByte(int a) { return mem[a] & 0xFF; }
            public void setByte(int a, int v) { mem[a] = (byte) v; }
        };
        var at = BattleFoe.CRYSTAL;
        List<BattleFoe.Reading> seen = new ArrayList<>();
        var hook = BattleFoe.hook(seen::add);
        hook.accept(bus);
        mem[at.battleMode()] = 1; // a wild battle, the foe not out yet
        hook.accept(bus);
        mem[at.enemy() + BattleFoe.SPECIES] = 16; // Pidgey
        mem[at.enemy() + BattleFoe.HP + 1] = 20;
        hook.accept(bus);
        hook.accept(bus); // nothing new
        mem[at.enemy() + BattleFoe.HP + 1] = 12; // hit
        hook.accept(bus);
        mem[at.battleMode()] = 0;
        hook.accept(bus);
        hook.accept(bus);

        assertThat(seen).hasSize(3);
        assertThat(seen.get(0).wild()).isTrue();
        assertThat(seen.get(1).mon()[BattleFoe.HP + 1]).isEqualTo((byte) 12);
        assertThat(seen.get(2).mon()).isNull();

        mem[at.battleMode()] = 1;
        mem[at.linkMode()] = 1; // a link battle: never
        hook.accept(bus);
        assertThat(seen).hasSize(3);
    }

    @Test
    void cardHasStatsDvsAndHiddenPower() throws Exception {
        assumeTrue(Files.isRegularFile(CRYSTAL), "no Crystal ROM in data/roms");
        PokemonGen2 game = (PokemonGen2) GameProfile.forRom(Files.readAllBytes(CRYSTAL));
        byte[] mon = new byte[BattleFoe.SIZE];
        mon[BattleFoe.SPECIES] = (byte) 245; // Suicune
        mon[BattleFoe.LEVEL] = 40;
        mon[BattleFoe.MOVES] = 57; // Surf
        mon[BattleFoe.PP] = 15;
        mon[BattleFoe.DVS] = (byte) 0xFF;
        mon[BattleFoe.DVS + 1] = (byte) 0xFF;
        mon[BattleFoe.HP + 1] = 120;
        mon[BattleFoe.MAX_HP + 1] = (byte) 150;
        mon[BattleFoe.TYPES] = 0x15; // water
        mon[BattleFoe.TYPES + 1] = 0x15;
        Map<String, Object> c = BattleFoe.card("me", game, new BattleFoe.Reading(mon, true));

        assertThat(c).containsEntry("name", "Suicune").containsEntry("level", 40).containsEntry("tier", "S")
                .containsEntry("dvs", List.of(15, 15, 15, 15, 15)).containsEntry("dvTotal", 75).containsEntry("stars", 3)
                .containsEntry("hiddenPower", Map.of("type", "dark", "power", 70)).containsEntry("types", List.of("water"))
                .containsEntry("hp", 120).containsEntry("maxHp", 150);
        assertThat((List<?>) c.get("moves")).hasSize(1);
        assertThat(((Map<?, ?>) ((List<?>) c.get("moves")).get(0)).get("name")).isEqualTo("Surf");
    }
}

package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import dev.pppp.model.HallOfFameEntry;
import dev.pppp.model.PartyMon;
import dev.pppp.model.ScoreRow;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

/** The party detail, location and play time read from Gen 2 RAM, with names from the ROM. */
class Gen2PartyTest {
    static final int QUAGSIRE = 195, TOGEPI = 175, FERALIGATR = 160, LEFTOVERS = 0x92, SURF = 0x39, EARTHQUAKE = 0x59,
            GROUND = 0x04, ECRUTEAK = 22;

    @Test
    void goldAndCrystalReadTheSameParty() {
        for (Gen2Ram.At at : new Gen2Ram.At[] {Gen2Ram.GOLD, Gen2Ram.CRYSTAL}) {
            var g = new Gen2Ram(at);
            g.speciesName(QUAGSIRE, "QUAGSIRE");
            g.speciesName(FERALIGATR, "FERALIGATR");
            g.type(QUAGSIRE, Gen2Ram.WATER, GROUND);
            g.type(FERALIGATR, Gen2Ram.WATER, Gen2Ram.WATER);
            g.nameList(at.itemNames(), 0xFF, Map.of(LEFTOVERS, "LEFTOVERS"));
            g.nameList(at.moveNames(), 251, Map.of(SURF, "SURF", EARTHQUAKE, "EARTHQUAKE"));
            g.mon(0, QUAGSIRE, 34, Gen2Ram.PLAYER_ID, 0x2A, 0xAA); // shiny
            g.nickname(0, "MUDDY");
            g.hp(0, 30, 91);
            g.status(0, 0x08);
            g.item(0, LEFTOVERS);
            g.moves(0, SURF, EARTHQUAKE);
            int moves = at == Gen2Ram.CRYSTAL ? 0x10 * 0x4000 + 0x5AFB - 0x4000 : 0x10 * 0x4000 + 0x5AFE - 0x4000;
            for (int[] m : new int[][] {{SURF, Gen2Ram.WATER}, {EARTHQUAKE, GROUND}}) { // Moves: animation (= id), .., type
                g.rom[moves + (m[0] - 1) * 7] = (byte) m[0];
                g.rom[moves + (m[0] - 1) * 7 + 3] = (byte) m[1];
            }
            g.egg(1, TOGEPI);
            g.nickname(1, "EGG");
            g.mon(2, FERALIGATR, 50, Gen2Ram.PLAYER_ID);
            g.nickname(2, "FERALIGATR");
            g.hp(2, 0, 150);
            g.status(2, 0x40); // paralysed, but fainted wins
            byte[] ecruteak = PokemonRedTest.encode("ECRUTEAK CITY");
            ecruteak[8] = 0x1F; // the line break of landmark names
            g.location(4, 3, 3, ECRUTEAK, ecruteak); // ECRUTEAK_POKECENTER_1F, INDOOR
            g.hours(12);
            g.minutes(5);

            var profile = g.profile();
            Gen2Save save = profile.read(g.ram());

            assertThat(save.members()).as(at.header()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("detail")
                    .containsExactly(
                    new PartyMon(QUAGSIRE, "Quagsire", "MUDDY", 34, 30, 91, "PSN", "Leftovers",
                            List.of("Surf", "Earthquake"), true, false, List.of("water", "ground"),
                            List.of("water", "ground")),
                    new PartyMon(TOGEPI, "Egg", null, 1, 12, 12, null, null, List.of(), false, true, List.of(), List.of()),
                    new PartyMon(FERALIGATR, "Feraligatr", null, 50, 0, 150, "FNT", null, List.of(), false, false,
                            List.of("water"), List.of()));
            assertThat(save.location()).isEqualTo("Ecruteak City · Pokémon Center");
            assertThat(save.map()).isEqualTo("ECRUTEAK_POKECENTER_1F");
            assertThat(save.trainerName()).isEqualTo("KRIS");
            assertThat(PokemonGen2.playTime(save)).isEqualTo("12:05");
            assertThat(profile.summary(save).playTime()).isEqualTo("12:05");
            assertThat(save.members().stream().map(ScoreRow.Member::of)).containsExactly(
                    new ScoreRow.Member(QUAGSIRE, 34, 33, "PSN", true, false),
                    new ScoreRow.Member(TOGEPI, 1, 100, null, false, true),
                    new ScoreRow.Member(FERALIGATR, 50, 0, "FNT", false, false));
        }
    }

    @Test
    void eachMemberHasItsStatsTrainingAndQuality() {
        var g = new Gen2Ram(Gen2Ram.CRYSTAL);
        g.speciesName(QUAGSIRE, "QUAGSIRE");
        g.mon(0, QUAGSIRE, 34, Gen2Ram.PLAYER_ID, 0xFE, 0xDC); // Atk 15 Def 14 Spd 13 Spc 12: HP 1010 = 10
        int base = Gen2Ram.CRYSTAL.party() + 8;
        for (int i = 0; i < 5; i++) g.put(base + 0x0B + 2 * i, (byte) 0x27, (byte) 0x10); // 10000 Stat Exp each
        g.set(base + 0x1B, 255);
        g.set(base + 0x1C, 0x13); // strain 1, 3 days left
        for (int i = 0; i < 6; i++) g.put(base + 0x24 + 2 * i, (byte) 0, (byte) (90 + i));
        g.egg(1, TOGEPI);

        var members = g.profile().read(g.ram()).members();
        var d = members.get(0).detail();
        assertThat(d.stats()).containsExactly(90, 91, 92, 93, 94, 95);
        assertThat(d.statExp()).containsExactly(10000, 10000, 10000, 10000, 10000);
        assertThat(d.dvs()).containsExactly(10, 15, 14, 13, 12);
        assertThat(d.happiness()).isEqualTo(255);
        assertThat(d.pokerus()).isEqualTo("infected");
        // DVs 64 of 75 -> 51; Stat Exp 5 x 100 of 1275 -> 16: 67, two stars.
        assertThat(d.quality()).isEqualTo(67);
        assertThat(d.stars()).isEqualTo(2);
        assertThat(members.get(1).detail()).as("an egg").isNull();
    }

    @Test
    void thePartyAsLastSavedComesFromTheBatterySave() {
        var g = new Gen2Ram(Gen2Ram.CRYSTAL);
        g.speciesName(QUAGSIRE, "QUAGSIRE");
        g.mon(0, QUAGSIRE, 34, Gen2Ram.PLAYER_ID, 0xFE, 0xDC);
        g.set(Gen2Ram.CRYSTAL.party() + 8 + 0x1B, 200);
        g.egg(1, TOGEPI);
        // sPokemonData (pokecrystal11.sym 1:A865) holds wPokemonData (wPartyCount, DCD7) as the game saved it.
        byte[] sav = new byte[0x8000];
        int party = Gen2Ram.CRYSTAL.party() - Gen2Ram.CRYSTAL.id();
        System.arraycopy(g.mem, party, sav, 0x2000 + 0xA865 - 0xA000, g.mem.length - party);
        assertThat(g.profile().savedParty(sav)).as("never saved: no check value").isEmpty();

        sav[0x2000 + 0xA008 - 0xA000] = 99; // sCheckValue1
        var saved = g.profile().savedParty(sav);
        assertThat(saved).extracting(PartyMon::species, PartyMon::egg).containsExactly(
                Tuple.tuple(QUAGSIRE, false), Tuple.tuple(TOGEPI, true));
        assertThat(saved.get(0).detail().dvs()).containsExactly(10, 15, 14, 13, 12);
        assertThat(saved.get(0).detail().happiness()).isEqualTo(200);
        assertThat(g.profile().savedParty(null)).isEmpty();
    }

    @Test
    void hallOfFameComesFromTheSaveNewestFirst() {
        for (var at : List.of(Gen2Ram.CRYSTAL, Gen2Ram.GOLD)) {
            var g = new Gen2Ram(at);
            g.speciesName(QUAGSIRE, "QUAGSIRE");
            g.speciesName(FERALIGATR, "FERALIGATR");
            byte[] sav = new byte[0x8000];
            int from = 0x2000 + (at == Gen2Ram.CRYSTAL ? 0xB2C0 : 0xB21A) - 0xA000;
            hofMon(sav, from + 1, FERALIGATR, 55, 0x2A, 0xAA, "GATOR"); // win 2: Feraligatr alone, shiny
            sav[from + 1 + 16] = (byte) 0xFF;
            sav[from] = 2;
            hofMon(sav, from + 98 + 1, QUAGSIRE, 40, 0, 0, "QUAGSIRE"); // win 1: kept its name
            hofMon(sav, from + 98 + 17, FERALIGATR, 41, 0, 0, "GATOR");
            sav[from + 98 + 33] = (byte) 0xFF;
            sav[from + 98] = 1;
            assertThat(g.profile().hallOfFame(sav)).as("never saved").isEmpty();

            sav[0x2000 + 0xA008 - 0xA000] = 99;
            var hof = g.profile().hallOfFame(sav);
            assertThat(hof.keySet()).containsExactly(2, 1);
            assertThat(hof.get(2)).containsExactly(new HallOfFameEntry.Mon(FERALIGATR, "Feraligatr", "GATOR", 55, true));
            assertThat(hof.get(1)).containsExactly(new HallOfFameEntry.Mon(QUAGSIRE, "Quagsire", null, 40, false),
                    new HallOfFameEntry.Mon(FERALIGATR, "Feraligatr", "GATOR", 41, false));
        }
    }

    /** A hof_mon: species, ID word, DVs word, level, a 10-byte nickname ($50-terminated). */
    private static void hofMon(byte[] sav, int at, int species, int level, int atkDef, int spdSpc, String nickname) {
        sav[at] = (byte) species;
        sav[at + 3] = (byte) atkDef;
        sav[at + 4] = (byte) spdSpc;
        sav[at + 5] = (byte) level;
        byte[] name = PokemonRedTest.encode(nickname);
        Arrays.fill(sav, at + 6, at + 16, (byte) 0x50);
        System.arraycopy(name, 0, sav, at + 6, Math.min(name.length, 10));
    }

    @Test
    void qualityStarsFollowDvsAndTraining() {
        var none = List.of(0, 0, 0, 0, 0);
        assertThat(PartyMon.Detail.of(List.of(), none, List.of(7, 7, 8, 7, 8), 70, null, List.of()).stars()).as("average, fresh").isZero();
        assertThat(PartyMon.Detail.of(List.of(), List.of(65535, 65535, 65535, 65535, 65535), List.of(15, 15, 15, 15, 15), 70, null, List.of()))
                .extracting(PartyMon.Detail::quality, PartyMon.Detail::stars).containsExactly(100, 3);
        assertThat(PartyMon.Detail.of(List.of(), none, List.of(15, 15, 15, 15, 15), 70, null, List.of()).stars()).as("perfect, fresh").isEqualTo(2);
        assertThat(PartyMon.Detail.pokerus(0)).isNull();
        assertThat(PartyMon.Detail.pokerus(0x10)).isEqualTo("cured");
    }

    @Test
    void unknownPlacesAndHalfWrittenMembersGiveNothing() {
        var g = new Gen2Ram(Gen2Ram.CRYSTAL);
        g.mon(0, QUAGSIRE, 34, Gen2Ram.PLAYER_ID);
        assertThat(g.profile().read(g.ram()).location()).isNull(); // no map yet: group 0
        g.location(20, 2, 3, 0, PokemonRedTest.encode("SPECIAL")); // TRADE_CENTER: SPECIAL_MAP, the room alone
        assertThat(g.profile().read(g.ram()).location()).isEqualTo("Trade Center");
        g.map(27, 1); // no such group
        assertThat(g.profile().read(g.ram()).location()).isNull();
        g.hp(0, 92, 91); // HP above max HP: mid-write
        assertThat(g.profile().read(g.ram())).isNull();
    }

    @Test
    void outdoorsIsTheLandmarkAndMapNumbersArePerGame() {
        byte[] ecruteak = PokemonRedTest.encode("ECRUTEAK CITY");
        ecruteak[8] = 0x1F; // the line break of landmark names
        for (Gen2Ram.At at : new Gen2Ram.At[] {Gen2Ram.GOLD, Gen2Ram.CRYSTAL}) {
            var g = new Gen2Ram(at);
            g.location(4, 9, 1, ECRUTEAK, ecruteak); // ECRUTEAK_CITY, TOWN
            g.rom[at.landmarks() + ECRUTEAK * 4] = (byte) 76; // the cursor sprite's x, y in Landmarks
            g.rom[at.landmarks() + ECRUTEAK * 4 + 1] = (byte) 60;
            var save = g.profile().read(g.ram());
            assertThat(save.location()).isEqualTo("Ecruteak City");
            assertThat(save.pin()).isEqualTo(new dev.pppp.model.MapPin("johto", 68, 44)); // less the sprite offset
            g.set(at.mapGroup() + 2, 5); // wYCoord
            g.set(at.mapGroup() + 3, 7); // wXCoord
            g.set(at == Gen2Ram.CRYSTAL ? 0xD4DE : 0xD205, 12); // wPlayerDirection: OW_RIGHT
            assertThat(g.profile().read(g.ram()).spot())
                    .isEqualTo(new dev.pppp.model.MapSpot(g.profile().read(g.ram()).map(), 7, 5, "right"));
        }
        // Crystal added maps to the dungeons group: Mt. Mortar's first map is 3.49 in Gold, 3.57 in Crystal.
        var gold = new Gen2Ram(Gen2Ram.GOLD);
        gold.map(3, 49);
        assertThat(gold.profile().read(gold.ram()).map()).isEqualTo("MOUNT_MORTAR_1F_OUTSIDE");
        var crystal = new Gen2Ram(Gen2Ram.CRYSTAL);
        crystal.map(3, 57);
        assertThat(crystal.profile().read(crystal.ram()).map()).isEqualTo("MOUNT_MORTAR_1F_OUTSIDE");
    }

    @Test
    void roomNames() {
        assertThat(PokemonGen2.place("ELMS_LAB", false, "New Bark Town")).isEqualTo("New Bark Town · Elm's Lab");
        assertThat(PokemonGen2.place("PLAYERS_HOUSE_2F", false, "New Bark Town")).isEqualTo("New Bark Town · Your House 2F");
        assertThat(PokemonGen2.place("VIOLET_POKECENTER_1F", false, "Violet City")).isEqualTo("Violet City · Pokémon Center");
        assertThat(PokemonGen2.place("VIOLET_MART", false, "Violet City")).isEqualTo("Violet City · Poké Mart");
        assertThat(PokemonGen2.place("VIOLET_GYM", false, "Violet City")).isEqualTo("Violet City · Gym");
        assertThat(PokemonGen2.place("RADIO_TOWER_3F", false, "Radio Tower")).isEqualTo("Goldenrod City · Radio Tower 3F");
        assertThat(PokemonGen2.place("BURNED_TOWER_B1F", false, "Burned Tower")).isEqualTo("Ecruteak City · Burned Tower B1F");
        assertThat(PokemonGen2.place("OLIVINE_LIGHTHOUSE_2F", false, "Lighthouse")).isEqualTo("Olivine City · Lighthouse 2F");
        assertThat(PokemonGen2.place("RUINS_OF_ALPH_HO_OH_CHAMBER", false, "Ruins of Alph")).isEqualTo("Ruins of Alph · Ho-Oh Chamber");
        assertThat(PokemonGen2.place("MOUNT_MORTAR_B1F", false, "Mt. Mortar")).isEqualTo("Mt. Mortar · B1F");
        assertThat(PokemonGen2.place("MR_POKEMONS_HOUSE", false, "Route 30")).isEqualTo("Route 30 · Mr. Pokémon's House");
        assertThat(PokemonGen2.place("GOLDENROD_PP_SPEECH_HOUSE", false, "Goldenrod City")).isEqualTo("Goldenrod City · House");
        assertThat(PokemonGen2.place("ILEX_FOREST", false, "Ilex Forest")).isEqualTo("Ilex Forest");
        assertThat(PokemonGen2.place("ROUTE_32", true, "Route 32")).isEqualTo("Route 32");
        assertThat(PokemonGen2.place("POKECENTER_2F", false, null)).isEqualTo("Pokémon Center 2F");
        assertThat(PokemonGen2.place("COLOSSEUM", false, null)).isEqualTo("Colosseum");
    }

    @Test
    void statusBits() {
        assertThat(PokemonGen2.status(0x03, 10)).isEqualTo("SLP");
        assertThat(PokemonGen2.status(0x10, 10)).isEqualTo("BRN");
        assertThat(PokemonGen2.status(0x20, 10)).isEqualTo("FRZ");
        assertThat(PokemonGen2.status(0x40, 10)).isEqualTo("PAR");
        assertThat(PokemonGen2.status(0, 10)).isNull();
    }
}

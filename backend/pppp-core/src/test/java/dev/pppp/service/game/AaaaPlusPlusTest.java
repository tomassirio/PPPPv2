package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class AaaaPlusPlusTest {
    private static final Path DATA = Path.of("../../data");

    @Test
    void rewardIsShinyPorygon2WithTriAttack() {
        GiftMon.Spec spec = AaaaPlusPlus.spec(AaaaPlusPlus.GIFT);
        assertThat(spec).isNotNull();
        assertThat(spec.species()).isEqualTo("Porygon2");
        assertThat(spec.shiny()).isTrue();
        assertThat(spec.egg()).isFalse();
        assertThat(spec.moves()).contains("Tri Attack");
        assertThat(AaaaPlusPlus.spec("aaaa-plus-1")).isNull();
        assertThat(AaaaPlusPlus.spec("mew")).isNull();
    }

    @Test
    void teamIsLevel121WithHeldItemsAndFitsInBankTail() {
        assertThat(V1Red.PLUS_PLUS_RECORD[5] & 0xFF).as("TRAINERTYPE_ITEM_MOVES").isEqualTo(3);
        assertThat(V1Red.PLUS_PLUS_RECORD.length).isLessThanOrEqualTo(0x40 - 3);
        for (int i = 0; i < 6; i++) {
            assertThat(V1Red.PLUS_PLUS_RECORD[6 + i * 7] & 0xFF).isEqualTo(121);
            assertThat(V1Red.PLUS_PLUS_RECORD[6 + i * 7 + 2] & 0xFF).isGreaterThan(0);
        }
    }

    @Test
    void seenTextFitsAndIsValidCharmap() {
        assertThat(AaaaPlusPlus.SEEN[0] & 0xFF).isEqualTo(0x00);
        assertThat(AaaaPlusPlus.SEEN[AaaaPlusPlus.SEEN.length - 1] & 0xFF).isEqualTo(0x57);
        // "0x79" in Gen 2 charmap: '0'=0xF6, 'x'=0xB7, '7'=0xFD, '9'=0xFF
        assertThat(Arrays.copyOfRange(AaaaPlusPlus.SEEN, 1, 5))
                .containsExactly((byte) 0xF6, (byte) 0xB7, (byte) 0xFD, (byte) 0xFF);
        assertThat(AaaaPlusPlus.SEEN.length).isLessThanOrEqualTo(0x40);
    }

    @Test
    void spriteGlitchesKeepRecognizableSilhouetteAndMutatePixels() {
        byte[] overworld = new byte[12 * 16];
        Arrays.fill(overworld, (byte) 0x3C);
        byte[] glitchedOw = AaaaPlusPlus.glitchOverworldTiles(overworld, 1, false);
        assertThat(glitchedOw).hasSize(overworld.length).isNotEqualTo(overworld);
        int unchangedOw = 0;
        for (int i = 0; i < overworld.length; i++) if (glitchedOw[i] == overworld[i]) unchangedOw++;
        assertThat(unchangedOw).as("most overworld bytes stay intact so Red is recognizable")
                .isGreaterThan(overworld.length / 2);

        byte[] frontpic = new byte[49 * 16];
        Arrays.fill(frontpic, (byte) 0x5A);
        byte[] glitchedFp = AaaaPlusPlus.glitchFrontpicTiles(frontpic, 2);
        assertThat(glitchedFp).hasSize(frontpic.length).isNotEqualTo(frontpic);
        int unchangedFp = 0;
        for (int i = 0; i < frontpic.length; i++) if (glitchedFp[i] == frontpic[i]) unchangedFp++;
        assertThat(unchangedFp).as("most frontpic bytes stay intact so trainer and Pokémon are recognizable")
                .isGreaterThan(frontpic.length / 2);
    }

    @Test
    void glitchedPngProducesValidModifiedImage() throws Exception {
        BufferedImage img = new BufferedImage(56, 56, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 56; y++) {
            for (int x = 0; x < 56; x++) {
                img.setRGB(x, y, 0xFF000000 | ((x * 4) << 16) | ((y * 4) << 8) | 0x80);
            }
        }
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        ImageIO.write(img, "png", raw);
        byte[] out = AaaaPlusPlus.glitched(raw.toByteArray());
        assertThat(out).isNotEqualTo(raw.toByteArray());
        BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(out));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(56);
        assertThat(decoded.getHeight()).isEqualTo(56);
    }

    @Test
    void glitchedGhostSpriteModifiesPixelsWhileKeepingSize() {
        int[] clean = new int[16 * 16];
        Arrays.fill(clean, 0xFFE04848);
        int[] glitched = Ghosts.glitchSprite(clean, 3);
        assertThat(glitched).hasSize(clean.length).isNotEqualTo(clean);
        int unchanged = 0;
        for (int i = 0; i < clean.length; i++) if (glitched[i] == clean[i]) unchanged++;
        assertThat(unchanged).isGreaterThan(clean.length / 2);
    }

    @Test
    void beatingAaaaPlusPlusGrantsEnoughTrainerScoreForSPlus() {
        var low = new dev.pppp.model.TrainerScore(680, "Champion", "A", 200, 150, 90, 120, 60, 40, 20);
        var boostedLow = TrainerScoring.withAaaaPlusPlus(low);
        assertThat(boostedLow.score()).isGreaterThanOrEqualTo(920);
        assertThat(boostedLow.grade()).isEqualTo("S+");
        assertThat(boostedLow.title()).isEqualTo("Pokémon Master");
        assertThat(TrainerScoring.best(boostedLow, low).grade()).isEqualTo("S+");

        var high = new dev.pppp.model.TrainerScore(860, "Mt. Silver Legend", "S", 200, 220, 130, 140, 80, 50, 40);
        var boostedHigh = TrainerScoring.withAaaaPlusPlus(high);
        assertThat(boostedHigh.score()).isEqualTo(960);
        assertThat(boostedHigh.grade()).isEqualTo("S+");
    }

    static Stream<Path> roms() throws Exception {
        if (!Files.isDirectory(DATA.resolve("roms"))) return Stream.of();
        try (var files = Files.list(DATA.resolve("roms"))) {
            return files.filter(p -> p.toString().endsWith(".gbc")).sorted().toList().stream();
        }
    }

    @ParameterizedTest(allowZeroInvocations = true)
    @MethodSource("roms")
    void patchesRedInRealRomWithMaxDvsLv121AndItems(Path rom) throws Exception {
        byte[] original = Files.readAllBytes(rom);
        AaaaPlus.Layout at = AaaaPlus.layout(original);
        assumeTrue(at != null, "not Gold, Silver or Crystal");
        V1Red red = new V1Red();
        byte[] old = red.patch(original);
        byte[] out = red.plusPlus(old);
        assertThat(out).isNotSameAs(old);
        int dvs = at.dvs() + (0x3F - 1) * 2;
        assertThat(new int[] {out[dvs] & 0xFF, out[dvs + 1] & 0xFF}).containsExactly(0xFF, 0xFF);
        assertThat(out[at.script() + 0x24] & 0xFF).isEqualTo(at.pause());
        assertThat(out[at.events() + 0x12] & 0xFF).isEqualTo(0xF0);
        int text = (out[at.script() + 6] & 0xFF | (out[at.script() + 7] & 0xFF) << 8) - 0x4000 + at.script() / 0x4000 * 0x4000;
        assertThat(Arrays.copyOfRange(out, text, text + AaaaPlusPlus.SEEN.length)).isEqualTo(AaaaPlusPlus.SEEN);

        PokemonGen2 game = PokecenterDig.game(original).orElseThrow().maps();
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("ARTICUNO", List.of("LEFTOVERS", "ICE BEAM", "REST", "SLEEP TALK", "WHIRLWIND"));
        expected.put("DRAGONITE", List.of("MIRACLEBERRY", "THUNDER WAVE", "EARTHQUAKE", "ICE BEAM", "HAZE"));
        expected.put("CHARIZARD", List.of("CHARCOAL", "FIRE BLAST", "EARTHQUAKE", "ROCK SLIDE", "BELLY DRUM"));
        expected.put("ZAPDOS", List.of("LEFTOVERS", "THUNDERBOLT", "DRILL PECK", "REST", "SLEEP TALK"));
        expected.put("HYPNO", List.of("LEFTOVERS", "PSYCHIC", "THUNDER WAVE", "REFLECT", "REST"));
        expected.put("GOLEM", List.of("QUICK CLAW", "EARTHQUAKE", "ROCK SLIDE", "CURSE", "EXPLOSION"));
        int i = 0;
        for (var e : expected.entrySet()) {
            int at7 = 6 + i * 7;
            assertThat(V1Red.PLUS_PLUS_RECORD[at7] & 0xFF).isEqualTo(121);
            assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 1] & 0xFF).as(e.getKey()).isEqualTo(game.speciesId(e.getKey()));
            assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 2] & 0xFF).as(e.getKey() + " item").isEqualTo(game.itemId(e.getValue().get(0)));
            for (int m = 0; m < 4; m++) {
                assertThat(V1Red.PLUS_PLUS_RECORD[at7 + 3 + m] & 0xFF).as(e.getKey() + " " + e.getValue().get(m + 1))
                        .isEqualTo(game.moveId(e.getValue().get(m + 1)));
            }
            i++;
        }
        GiftMon.Spec reward = AaaaPlusPlus.spec(AaaaPlusPlus.GIFT);
        assertThat(game.speciesId(reward.species())).isEqualTo(AaaaPlusPlus.REWARD_DEX);
        assertThat(reward.moves()).allMatch(m -> game.moveId(m) != 0);
    }
}

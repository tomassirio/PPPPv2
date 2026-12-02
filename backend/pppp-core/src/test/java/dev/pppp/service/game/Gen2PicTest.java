package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class Gen2PicTest {
    private static byte[] bytes(int... b) {
        byte[] out = new byte[b.length];
        for (int i = 0; i < b.length; i++) out[i] = (byte) b[i];
        return out;
    }

    /** One of each command from home/decompress.asm, worked out by hand. */
    @Test
    void decompressesEveryCommand() {
        byte[] lz = bytes(0x00, // padding: data may start anywhere
                0x02, 0x41, 0x42, 0x43, // literal x3
                0x21, 0x07, // one byte x2
                0x42, 0x01, 0x02, // alternate two bytes x3
                0x61, // zero x2
                0x82, 0x00, 0x00, // repeat x3 from output start + 0
                0xA0, 0x00, 0x02, // bit-flipped copy x1 of output[2] (0x43 -> 0xC2)
                0xC2, 0x82, // backwards copy x3 from 3 before the end (output[11], [10], [9])
                0xE4, 0x04, 0x09, // LZ_LONG: command 1 (one byte), count 4 + 1
                0x83, 0x80, // repeat x4 from 1 before the end: overlapping, a run of the last byte
                0xFF);
        assertThat(Gen2Pic.decompress(lz, 1)).containsExactly(bytes(
                0x41, 0x42, 0x43, 0x07, 0x07, 0x01, 0x02, 0x01, 0x00, 0x00, 0x41, 0x42, 0x43, 0xC2, 0x42, 0x41, 0x00,
                0x09, 0x09, 0x09, 0x09, 0x09, 0x09, 0x09, 0x09, 0x09));
    }

    @Test
    void padsSmallPicsIntoTheSevenBySevenBox() {
        byte[] tiles = new byte[5 * 5 * 16];
        java.util.Arrays.fill(tiles, (byte) 0xFF); // every pixel colour 3
        int[][] px = Gen2Pic.frontpic(tiles, 5);
        assertThat(px).hasNumberOfRows(56);
        assertThat(px[0]).hasSize(56);
        // Columns 1-5, rows 2-6 (PadFrontpic .five).
        assertThat(px[16][8]).isEqualTo(3);
        assertThat(px[55][47]).isEqualTo(3);
        assertThat(px[15][8]).isZero();
        assertThat(px[16][7]).isZero();
        assertThat(px[55][48]).isZero();

        px = Gen2Pic.frontpic(new byte[6 * 6 * 16 + 100], 6); // extra animation tiles after the pic are ignored
        assertThat(px).hasNumberOfRows(56);
    }

    /** Every move's description comes out of the real cartridges there (data/moves/descriptions.asm). */
    @Test
    void movesHaveTheirDescriptions() throws IOException {
        Path dir = Path.of(System.getenv().getOrDefault("PPPP_ROMS", "../../data/roms"));
        List<PokemonGen2> profiles = (Files.isDirectory(dir) ? listGbc(dir) : List.<Path>of()).stream()
                .map(Gen2PicTest::profile).filter(p -> p != null).toList();
        assumeTrue(!profiles.isEmpty(), "no Gold/Silver/Crystal ROM in " + dir.toAbsolutePath());
        for (PokemonGen2 p : profiles) {
            assertThat(p.moveDescription(1)).isEqualTo("Pounds with forelegs or tail.");
            assertThat(p.moveDescription(2)).isEqualTo("Has a high critical hit ratio.");
            assertThat(p.moveDescription(65)).isEqualTo("A strong, spinning-peck attack.");
            assertThat(p.moveDescription(245)).isEqualTo("A powerful first-strike move.");
            assertThat(p.moveDescription(57)).isEqualTo("A strong water-type attack.");
            assertThat(p.moveDescription(251)).isEqualTo("Party Pokémon join in the attack.");
            for (int m = 1; m <= 251; m++) assertThat(p.moveDescription(m)).as("move " + m).isNotBlank();
        }
    }

    /** PowerRating's base stat totals are BaseData's (pret data/pokemon/base_stats) in every real cartridge there. */
    @Test
    void baseStatTotalsAreTheRoms() throws IOException {
        Path dir = Path.of(System.getenv().getOrDefault("PPPP_ROMS", "../../data/roms"));
        List<Path> roms = Files.isDirectory(dir) ? listGbc(dir) : List.of();
        assumeTrue(!roms.isEmpty(), "no ROM in " + dir.toAbsolutePath());
        for (Path file : roms) {
            byte[] rom = Files.readAllBytes(file);
            String s = new String(rom, StandardCharsets.ISO_8859_1);
            int at = s.indexOf(new String(bytes(1, 45, 49, 49, 45, 65, 65), StandardCharsets.ISO_8859_1));
            assertThat(at).as(file + ": Bulbasaur's base stats").isNotNegative();
            for (int dex = 1; dex <= 251; dex++) {
                int e = at + 32 * (dex - 1), bst = 0;
                assertThat(rom[e] & 0xFF).isEqualTo(dex);
                for (int i = 1; i <= 6; i++) bst += rom[e + i] & 0xFF;
                assertThat(PowerRating.bst(dex)).as(file + " #" + dex).isEqualTo(bst);
            }
        }
    }

    /**
     * Against the real cartridges when they are there (not in CI): PPPP_ROMS, or the repo's data/roms. Every
     * species and the 8 Johto badges draw; Kanto badges have no art.
     */
    @Test
    void drawsEverySpeciesAndTheJohtoBadgesFromRealRoms() throws IOException {
        Path dir = Path.of(System.getenv().getOrDefault("PPPP_ROMS", "../../data/roms"));
        List<Path> roms = Files.isDirectory(dir) ? listGbc(dir) : List.of();
        List<PokemonGen2> profiles = roms.stream().map(Gen2PicTest::profile).filter(p -> p != null).toList();
        assumeTrue(!profiles.isEmpty(), "no Gold/Silver/Crystal ROM in " + dir.toAbsolutePath());
        for (PokemonGen2 p : profiles) {
            for (int id = 1; id <= 251; id++) assertThat(size(p.icon(id))).as("#" + id).isEqualTo(56);
            for (int n = 0; n < 8; n++) assertThat(size(p.badge(n))).as("badge " + n).isEqualTo(16);
            assertThat(p.badge(8)).isNull();
            assertThat(p.icon(252)).isNull();
            // The Egg (EGG, 253): its own 40x40 pic, padded into the box; an oval, not noise or an empty square.
            var egg = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(p.icon(PokemonGen2.EGG)));
            assertThat(egg.getWidth()).isEqualTo(56);
            int opaque = 0, corners = 0;
            for (int y = 0; y < 56; y++) {
                for (int x = 0; x < 56; x++) {
                    if ((egg.getRGB(x, y) >>> 24) == 0) continue;
                    opaque++;
                    if ((x < 12 || x > 43) && (y < 22 || y > 51)) corners++;
                }
            }
            assertThat(opaque).as("egg pixels").isBetween(400, 1400);
            assertThat(corners).as("an oval leaves the box's corners empty").isLessThan(40);
        }
    }

    /**
     * Indoors, the world map shows the player at the door they came in by: in the player's house, with the Dig warp
     * saying they entered by New Bark Town's warp 2, they stand on that door (13, 5 in pret's new_bark_town.asm).
     */
    @Test
    void indoorsThePlayerStandsAtTheDoorTheyCameInBy() throws IOException {
        Path dir = Path.of(System.getenv().getOrDefault("PPPP_ROMS", "../../data/roms"));
        List<Path> roms = Files.isDirectory(dir) ? listGbc(dir) : List.of();
        List<PokemonGen2> profiles = roms.stream().map(Gen2PicTest::profile).filter(p -> p != null).toList();
        assumeTrue(!profiles.isEmpty(), "no Gold/Silver/Crystal ROM in " + dir.toAbsolutePath());
        for (PokemonGen2 p : profiles) {
            String[][] ids = PokemonGen2.mapConstants(p.version().equals("Crystal"));
            int[] town = find(ids, "NEW_BARK_TOWN"), house = find(ids, "PLAYERS_HOUSE_1F");
            int dig = p.version().equals("Crystal") ? 0xDCA9 : 0xD9F2;
            byte[] mem = new byte[0x2000];
            mem[dig - 0xC000] = 2;
            mem[dig + 1 - 0xC000] = (byte) town[0];
            mem[dig + 2 - 0xC000] = (byte) town[1];
            Ram ram = new Ram(0xC000, mem);
            assertThat(p.spot(ram, house[0], house[1]))
                    .isEqualTo(new dev.pppp.model.MapSpot("NEW_BARK_TOWN", 13, 5, "down"));
            mem[dig + 1 - 0xC000] = 0; // never been outside
            assertThat(p.spot(ram, house[0], house[1])).isNull();
        }
    }

    /**
     * Against a real Crystal: Cherrygrove's neighbours, people and (no) grass; Route 29's grass and its night
     * Pokémon (pret data/wild/johto_grass.asm: Hoothoot and Rattata); a walking sprite's six-frame sheet.
     */
    @Test
    void readsWhatStandsOnACrystalMap() throws IOException {
        Path dir = Path.of(System.getenv().getOrDefault("PPPP_ROMS", "../../data/roms"));
        byte[] rom = null;
        for (Path p : Files.isDirectory(dir) ? listGbc(dir) : List.<Path>of()) {
            byte[] b = Files.readAllBytes(p);
            if (Gen2MapArt.fits(b)) rom = b;
        }
        assumeTrue(rom != null, "no Crystal ROM in " + dir.toAbsolutePath());
        Gen2MapArt art = new Gen2MapArt(rom);
        var city = art.info("CHERRYGROVE_CITY", Gen2MapArt.DAY, 20);
        assertThat(city.neighbours()).contains(new Gen2MapArt.Neighbour("ROUTE_29", 20, 0));
        assertThat(city.npcs()).anySatisfy(n -> {
            assertThat(n.x()).isEqualTo(27); // the teacher walking left and right, pret maps/CherrygroveCity.asm
            assertThat(n.y()).isEqualTo(12);
            assertThat(n.move()).isEqualTo("leftright");
        });
        assertThat(city.grass()).isEmpty();
        var route = art.info("ROUTE_29", Gen2MapArt.NITE, 20);
        assertThat(route.grass()).isNotEmpty();
        assertThat(route.wild()).containsExactlyInAnyOrder(163, 19);
        assertThat(art.outdoor("ROUTE_29")).isTrue();
        assertThat(art.outdoor("CHERRYGROVE_POKECENTER_1F")).isFalse();
        var sheet = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(art.npcSheet(41, 1, Gen2MapArt.DAY)));
        assertThat(sheet.getHeight()).isEqualTo(96);
        assertThat(art.npcSheet(0, 0, Gen2MapArt.DAY)).isNull();
    }

    private static int[] find(String[][] ids, String map) {
        for (int g = 1; g < ids.length; g++) for (int n = 1; n < ids[g].length; n++) if (ids[g][n].equals(map)) return new int[] {g, n};
        throw new AssertionError(map);
    }

    private static List<Path> listGbc(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.toString().endsWith(".gbc")).toList();
        }
    }

    private static PokemonGen2 profile(Path rom) {
        try {
            return PokemonGen2.forRom(Files.readAllBytes(rom));
        } catch (IOException e) {
            return null;
        }
    }

    private static int size(byte[] png) throws IOException {
        assertThat(png).isNotNull();
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(img.getWidth()).isEqualTo(img.getHeight());
        return img.getWidth();
    }

    @Test
    void iconsAreCentredOnTheirDrawnPixels() throws IOException {
        int[][] px = new int[56][56];
        for (int y = 40; y < 56; y++) for (int x = 8; x < 24; x++) px[y][x] = 3; // a 16x16 block, bottom-left
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(Gen2Pic.png(px, new int[] {0xFFFFFFFF, 0, 0, 0xFF000000})));
        int minX = 56, minY = 56, maxX = -1, maxY = -1;
        for (int y = 0; y < 56; y++) for (int x = 0; x < 56; x++) {
            if ((img.getRGB(x, y) >>> 24) == 0) continue;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        assertThat(new int[] {minX, minY, maxX, maxY}).containsExactly(20, 20, 35, 35);
    }
}
